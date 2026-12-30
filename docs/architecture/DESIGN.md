# Tourney Manager 架构设计（v1）

> 本文档记录 Tourney Manager 从 MVP 演进为通用 osu! 赛事管理系统时的架构、选型取舍与核心规则。
> 接口细节见 [API_CONTRACT.md](API_CONTRACT.md)；前端视觉与信息架构见 [FRONTEND_DESIGN.md](FRONTEND_DESIGN.md)。

## 0. 对任务书的评估与调整

任务书目标明确、技术栈约束清晰，整体可行。按工程实践做了以下判断与调整（均为非阻塞决策，已直接落地）：

| 任务书条目 | 评估 | 落地方式 |
| --- | --- | --- |
| 先 `git init` 再提交基线 | 当前目录已是 Git 仓库，基线提交 `057ced8 everything starts here` 已存在 | 不重复初始化；工作在独立 worktree 分支进行 |
| 现有 `deploy/Caddyfile` | 仓库中实际并不存在 | 新建 `deploy/Caddyfile`，与"后端纯 API + 前端独立构建"一致 |
| 现有 `OsuLoginTest` | 仓库中实际只有 `TournamentApiTest` | 新建 `OsuLoginTest`，覆盖 OAuth 全流程与 state 防伪 |
| 自动化测试需离线稳定 | Testcontainers 依赖 Docker 与外网拉镜像，本机不满足 | 测试使用 H2（MySQL 兼容模式）+ 同一套 Flyway 脚本；另用真实 MySQL 8.0.46 做启动与端到端冒烟（见 §9） |
| "实时"OBS 视图 | SSE/WebSocket 增加部署复杂度，赛事数据变化频率低 | 公开只读快照接口 + 前端 5s 轮询，失败时保留上一帧 |
| 严格类型校验 | MVP 仅禁止"数字→字符串"强转 | 扩展为双向：JSON 字符串也不能强转为数字/布尔（`"1001"` → 400） |

## 1. 总体架构

```
浏览器 ──► Caddy ──┬─► /api/*  ──► Spring Boot 3.5（纯 API，spring.web.resources.add-mappings=false）
                  │                 ├─ Sa-Token 会话 / 赛事级 RBAC
                  │                 ├─ MyBatis Mapper ──► MySQL 8（Flyway 管理结构）
                  │                 └─ OsuApiClient ──► osu.ppy.sh（OAuth + API v2）
                  └─► 其他路径 ──► frontend/dist（Vue 3 SPA，history 模式回退 index.html）
```

- 后端按业务域分包：`auth`、`user`、`tournament`、`registration`、`coach`、`team`、`draft`、`prelim`、`battleroyale`、`icpc`、`mappool`、`qualifier`、`bracket`、`osu`、`dev`、`common`、`config`。每个域内为 `Entity / Mapper / Service / Controller` 四层；Controller 只做 DTO 校验与转发，所有业务规则、状态流转与鉴权都在 Service 层。
- 前端 `frontend/` 独立构建（Vite 8），开发期通过 Vite 代理 `/api` 到后端，生产由 Caddy 同源反代，因此无需 CORS。
- `maven` 构建产物只含后端；前端产物不进入 JAR（与 MVP 约束一致）。

## 2. 持久化：MySQL 8 + MyBatis + Flyway

### 2.1 为什么选 MySQL 8（而非 PostgreSQL）

1. **部署便利**：本机与目标运维环境已有 MySQL 8（8.0.46），团队/社区运维经验在国内 osu! 赛事圈更普遍；docker-compose 一行即可拉起。
2. **数据特点匹配**：赛事数据是典型的关系型、低写入量、强约束数据，不需要 PostgreSQL 的 JSONB、数组类型或复杂窗口函数；Seeding 计算在应用层完成以保证可测试性。
3. **约束能力足够**：项目要求 MySQL ≥ 8.0.19 以支持迁移中的 DROP CONSTRAINT，并强制执行 `CHECK` 约束，配合外键、唯一键可在数据库层兜底状态与区间合法性。
4. **字符集**：统一 `utf8mb4 / utf8mb4_0900_ai_ci`，覆盖 CJK 用户名、队名与 emoji。
5. **代价**：没有部分索引与 `NULLS NOT DISTINCT`；通过"允许多个 NULL 的唯一键 + 服务层校验"解决（如 entrants 的 `registration_id`/`team_id`）。

### 2.2 为什么用原生 MyBatis（而非 MyBatis-Plus）

- 赛事业务查询以显式 SQL 为主（分页过滤、聚合计数、批量 `IN`），原生 MyBatis 注解 Mapper + `<script>` 动态 SQL 足够，且 SQL 一眼可见、可审计。
- 不引入 MyBatis-Plus 的通用 CRUD 与分页插件，避免隐式 SQL 生成和与 Spring Boot 3.5 / MyBatis 版本耦合。
- **注入防护**：所有参数使用 `#{}` 预编译；唯一的 `${orderBy}` 只能取自服务层白名单（`createdAt|startDate|name` × `asc|desc`）。
- 统一 Mapper 风格：每个表一个 `@Mapper` 接口，`Optional<T>` 返回单行，`map-underscore-to-camel-case` 映射实体；枚举按名称存取。
- 坑与规范：非 `<script>` 的注解 SQL 中**不得**使用 XML 转义（`&lt;&gt;`），否则会原样发给数据库——该问题在真实 MySQL 冒烟中被发现并修复。

### 2.3 Flyway

- `spring.sql.init.mode=never`。Flyway 依次执行 `db/migration/` 下的 V1–V9，后续只追加 V10 及以上版本，禁止修改已发布脚本（`validate-on-migrate=true`）。
- V9 新增 `TournamentFormat.ICPC`（支持 TS1–TS16 队伍人数，默认 TS3）以及 4 张表：`icpc_configs`、`icpc_problems`、`icpc_team_rooms`、`icpc_attempts`。`OsuModels.GameInfo` 同步扩展 `startTime`/`endTime` 解析以支持按 MP 事件时间判定提交分钟数与封榜窗口。
- V8 将旧房间选手的未核实值移入 `legacy_snapshot`，保留来源 `LEGACY`。同房同人的多条自选图仅保留最大 ID 为有效提交，其余标为归档，原 ID 和所属选手记录保留。有效提交受 `(room_id, owner_entrant_id)` 唯一键约束，固定图的归属为空。
- V7 将报名、队员快照和赛事上下限的 BWS 扩为 `DECIMAL(12,2)`，弃权备注扩为 503 字符，并记录发布种子的赛段、算法及过期标记。
- V6 在 `br_game_roster` 保存抽图时的选手名单，主键为 `(game_id, entrant_id)`。升级时只按当前存活名单回填 LIVE 房间当前轮的非作废局，已结算的历史局保留原状。抽图、改分、作废和结算都先锁定房间行。写事务使用 READ COMMITTED 或在首次普通查询前获取行锁，以便读到等待期间已提交的成绩。
- V5 新增 `TournamentFormat.BATTLE_ROYALE` 以及 6 张表：`br_configs`、`br_rooms`、`br_room_players`、`br_room_maps`、`br_room_games`、`br_game_scores`。
- V1 包含 15 张表的全部主键、外键（含级联/置空策略）、唯一约束、`CHECK` 约束与查询索引；V3 新增 `tournaments.draft_mode` / `coach_enabled`（历史 `TEAM_DRAFT` 回填为 `CAPTAIN`）、`coach_registrations`、`team_coach_proposals`、`teams.coach_user_id` / `coach_registration_id`，并将 `draft_captains.registration_id` 改为可空以支持 `coach_registration_id`（`CHECK` 保证二者至少其一非空）；V4 新增 `tournaments.prelim_format`（`NONE|GROUP_STAGE|SWISS`）与 `grand_final_reset_enabled`、`BracketType.SPLIT_DOUBLE_ELIMINATION`、`StageType.{GROUP_1,GROUP_2,SWISS_1,SWISS_2}`、`BracketSection.{GROUP,SWISS}`、`bracket_matches.group_code/swiss_bucket`，以及 `group_stage_configs`、`group_entries`、`swiss_stage_configs`、`swiss_entries` 四张表。
- 同一套迁移脚本在 MySQL 8 与 H2（`MODE=MySQL`）上均可执行，测试与生产共享迁移。

### 2.4 数据模型概览

| 表 | 作用 | 关键约束 |
| --- | --- | --- |
| `users` | osu! 用户本地档案 | `osu_user_id` 唯一且 > 0 |
| `tournaments` | 赛事主表与配置 | 状态/赛制/模式/种子方法/对阵类型/`draft_mode`（`CAPTAIN\|COACH`）枚举 CHECK；`coach_enabled` 布尔标记；Rank/BWS/队伍人数区间 CHECK |
| `tournament_staff_roles` | 赛事级 Staff 角色 | `(tournament, user, role)` 唯一 |
| `registrations` | 个人赛报名 | `(tournament, osu_user_id)` 唯一；状态 CHECK |
| `coach_registrations` | 教练通道报名（V3） | `(tournament, user)` 与 `(tournament, osu_user_id)` 唯一；无 Rank/BWS 限制（`rank_value` 可空且 > 0）；状态 CHECK |
| `teams` / `team_members` / `team_join_requests` | 自由组队 | 赛事内队名（忽略大小写）唯一；成员/申请 `(team, user)` 唯一；V3 新增 `teams.coach_user_id` / `coach_registration_id`（FK `ON DELETE SET NULL`） |
| `team_coach_proposals` | 战队教练双向绑定请求（V3） | 方向 `TEAM_INVITE \| COACH_APPLY`；状态 `PENDING \| APPROVED \| REJECTED \| CANCELLED`；接受后自动取消同队/同教练其余 `PENDING` 请求 |
| `draft_sessions` / `draft_captains` / `draft_picks` | 蛇形选秀（V2/V3） | V3 中 `draft_captains.registration_id` 可空并新增 `coach_registration_id`（`(session, coach_registration)` 唯一，CHECK 至少其一非空） |
| `entrants` | 统一参赛席位（PLAYER 或 TEAM） | 每个报名/队伍至多一个席位；`seed_value > 0` |
| `stages` / `mappools` / `mappool_slots` | 赛段、图池、槽位 | 赛事内赛段类型唯一；每赛段一个图池；`(pool, category, order)` 与 `(pool, label)` 唯一 |
| `qualifier_sessions` / `qualifier_scores` | 资格赛场次与成绩 | `(session, entrant, slot)` 唯一；分数/准确率区间 CHECK |
| `group_stage_configs` / `group_entries` | 小组循环赛（V4） | 单赛事一份配置（组数 2–8、BO、普通/决胜局计分、双图池策略）；`(tournament, entrant)` 与 `(tournament, group_code, slot_number)` 唯一 |
| `swiss_stage_configs` / `swiss_entries` | 瑞士轮赛（V4） | 支持 `WIN_LOSS_BUCKET`（3胜/3败）与 `FIXED_ROUNDS`（固定轮次）、`pool1_until_round`；`(tournament, entrant)` 唯一 |
| `bracket_matches` | 对阵与晋级连线 | `(tournament, section, round, match)` 唯一（小组赛 `match_number` 在同一轮内跨组递增分配）；自引用外键 `next_match_id` / `loser_next_match_id`；V4 新增 `group_code` / `swiss_bucket` |
| `match_games` / `match_banpicks` | 单局成绩与 Ban/Pick | `(match, game_index)` 唯一；B/P `(match, slot)` 与 `(match, order)` 唯一 |

`entrants` 是关键抽象：个人赛、自由组队战队赛与蛇形选秀赛（`TEAM_DRAFT`）在报名/成队阶段走不同流程，但资格赛、Seeding、对阵、OBS 只面向 entrant，因此赛制差异被隔离在报名与选秀层。

## 3. 认证：Sa-Token + 手写 osu! OAuth

- 移除 Spring Security 与 `oauth2-client`，使用 `sa-token-spring-boot3-starter 1.38.0`。
- **登录 ID = osu! 用户 ID**；本地 `users` 表在每次 OAuth 回调时同步资料。
- Cookie：`satoken`，`HttpOnly`、`SameSite=Lax`、`Path=/`，`Secure` 由 `SA_TOKEN_COOKIE_SECURE` 控制（生产 HTTPS 必须为 true）；同时接受 `satoken` 请求头便于脚本调用。
- 会话存储默认内存（单节点）；多节点部署时加入 `sa-token-redis-jackson` 与 `spring-boot-starter-data-redis` 即可切换，无需改代码（见 README）。

### 3.1 OAuth 流程（`OsuOAuthController`）

1. `GET /api/auth/osu/login`：生成 32 字节安全随机 `state`，写入**服务端一次性存储**（TTL 5 分钟）并下发 `osu_oauth_state` HttpOnly Cookie（`Path=/api/auth/osu`），302 至 `https://osu.ppy.sh/oauth/authorize?...&scope=identify&state=...`。
2. `GET /api/auth/osu/callback`：要求 **URL state == Cookie state** 且能从服务端存储中**原子删除**（防 CSRF、防重放、防跨浏览器注入）；任何一项不满足返回 400 `INVALID_OAUTH_STATE`，此时不会调用 osu! 接口。
3. 以 `code` 换取 `access_token` → 调用 `/api/v2/me/osu` → `users` upsert → `StpUtil.login(osuUserId)` → 写会话 Cookie → 302 至前端 `/auth/callback?status=success`。
4. 用户拒绝授权或上游失败时 302 至 `/auth/callback?status=error&code=...`，不创建会话。用户 access token 只用于这一次 `/me` 调用，不落库。

### 3.2 超级管理员与 dev 快捷登录

- `OSU_ADMIN_IDS`（逗号分隔，兼容旧 `OSU_STAFF_IDS`）中的用户为系统超管，拥有所有赛事的全部权限；非法 ID 被忽略而不是导致启动失败。
- `DevAuthController` 与 `DevDataSeeder` 带 `@Profile("dev")`：**只有显式激活 `dev` profile 时 Bean 才存在**，生产默认根本不注册路由（测试验证返回 404）。

## 4. 赛事级 RBAC

### 4.1 角色与权限

| 角色 | 来源 | 权限点 |
| --- | --- | --- |
| `SUPER_ADMIN` | 环境变量 | 全部 |
| `HOST` / `ADMIN` | `tournament_staff_roles` | `manage review mappool qualifier bracket match staff view obs` |
| `MAPPOOLER` | 同上 | `mappool view` |
| `REFEREE` | 同上 | `qualifier match view` |
| `STREAMER` / `COMMENTATOR` | 同上 | `view obs` |
| `PLAYER` | 派生：已通过的个人报名或已通过战队的 ACTIVE 成员 | 无额外写权限（报名/组队对任意登录用户开放） |

特殊规则：仅 HOST/超管可授予或移除 HOST；最后一位 HOST 不可移除；创建赛事者自动成为 HOST。

### 4.2 鉴权实现

- 赛事权限的作用域来自路径或实体（例如 `match → tournament`），注解难以表达，因此**授权集中在 `TournamentAuthService`**：Service 方法第一步调用 `requirePermission(tournamentId, perm)` 或 `requireNotArchived`，Controller 不做权限判断，避免遗漏。
- `StpInterfaceImpl` 同时向 Sa-Token 暴露 `tournament:{id}:{perm}` 权限与 `TOURNAMENT_{id}_{ROLE}` 角色，便于未来在注解或网关层复用；`SaInterceptor` 已注册用于 `@SaCheckLogin` 等注解。
- 未发布资源的保护：草稿赛事对非 Staff 一律 404（不暴露存在性）；未发布图池仅 HOST/ADMIN/MAPPOOLER 可读（403 `MAPPOOL_UNPUBLISHED`）；比赛公开视图与 OBS 快照**从不返回**复核备注，且在图池未发布时不返回槽位详情。
- 前端根据 `myPermissions` 隐藏按钮只是体验优化，所有写接口均由后端独立校验（测试覆盖匿名 401、越权 403）。

## 5. 核心状态机

### 5.1 赛事生命周期

报名、组队、教练指派、选秀、资格赛计分和阶段推进在写事务中先锁定赛事行，再检查状态与归属。房间操作按赛事、房间的顺序加锁。报名和赛事状态更新的 WHERE 条件包含原状态，更新行数异常时返回 409。

赛事列表分页后仅对本页 ID 分表聚合，非空页执行列表、总数和汇总三条 SQL。公开名单、选秀看板、小组成绩、吃鸡总览及房间成绩按赛事或房间批量查询，在内存中按父 ID 分组。

```
DRAFT ─► REGISTRATION ─► QUALIFIERS ─► BRACKET ─► COMPLETED
  └──────────┴──────────────┴─────────────┴───────────┴──► ARCHIVED（终态，只读）
```

各阶段门控：报名/组队仅 `REGISTRATION`；报名、教练与队伍审核允许 `REGISTRATION/QUALIFIERS`；生成种子仅 `QUALIFIERS`；生成对阵仅 `BRACKET`；`ARCHIVED` 下所有写操作返回 409 `TOURNAMENT_ARCHIVED`。赛制、游戏模式、`draftTiming`、`draftMode` 与 `coachEnabled` 在离开 `DRAFT` 后锁定（`coachEnabled`：`SOLO_1V1` 强制 `false`，`TEAM_PREMADE` 可选，`TEAM_DRAFT` 随 `draftMode=COACH` 自动启用）。

### 5.2 报名 / 队伍 / 入队申请 / 教练角色

```
报名:    PENDING ─► APPROVED | WAITLISTED | REJECTED | WITHDRAWN
         WAITLISTED ─► APPROVED | REJECTED | WITHDRAWN
         APPROVED ─► WITHDRAWN          （REJECTED/WITHDRAWN 后选手可重新提交 → PENDING）
教练:    同报名状态机（无 Rank/BWS 限制；与选手报名/队伍成员/待处理邀请与申请互斥 → 409 ROLE_CONFLICT）
绑定提案: PENDING ─► APPROVED | REJECTED | CANCELLED（APPROVE 时自动取消同队/同教练其余 PENDING）
队伍:    DRAFT ─submit─► PENDING ─review─► APPROVED | WAITLISTED | REJECTED | WITHDRAWN
         REJECTED ─submit─► PENDING      （APPROVED 后成员锁定）
申请:    PENDING ─► APPROVED | REJECTED | CANCELLED（申请人撤回）
```

教练不计入 `teamMinSize`/`teamMaxSize` 队伍人数限制；在 `COACH` 选秀模式中，教练为非参赛角色（`draft_captains.coach_registration_id`），第 1 顺位选中的队员自动成为场上队长（`CAPTAIN`），并可在锁定成队前通过 `playing-captain` 切换。

`APPROVED` 会创建/激活 entrant；离开 `APPROVED` 会把 entrant 置为 `WITHDRAWN`，使名单公示、种子和对阵始终只看 ACTIVE 席位。

队伍可见性：`DRAFT` 队伍公开招募（`?recruiting=true`，仅展示 ACTIVE 成员），`APPROVED` 队伍进入公开名单；提交后处于 `PENDING / WAITLISTED / REJECTED / WITHDRAWN` 的队伍属于待审数据，只对本队成员与 Staff 可见。审核备注对公众始终隐藏。

### 5.3 比赛与单局

```
比赛:  SCHEDULED ─► LIVE ─► COMPLETED
           └─────────┴────► FORFEIT（终态，同样触发晋级/落位）
单局:  ACTIVE | WARMUP | REPLAYED | DISCONNECT_REVIEW | VOID
```

- 系列比分**只统计 `ACTIVE` 且胜者确定的局**，每次增改局后重算。
- `finalize` 前置条件：状态为 `LIVE`、待复核局为 0（`DISCONNECT_REVIEW` 或平分未裁定）、恰有一方达到 `bestOf/2+1`。

## 6. 资格赛与 Seeding

- 分数写入、导入、删除、作废有成绩的场次或参赛名单等输入变化会清除已发布的种子并标记过期。重新生成前禁止按旧种子推进。资格赛后选秀一旦锁队，就冻结个人计分范围。
- 计入槽位：资格赛图池中除 `TB` 外的槽位（若只有 TB 则全部计入）。
- 每个 entrant、每个槽位取所有**非 VOID 场次**中的最高分；完全没有成绩的 entrant 不进入榜单，缺失槽位按 0 参与比较。
- `TOTAL_SCORE`：最高分求和降序。
- `AVG_RANK`：逐槽位按分数并列排名（1,2,2,4），取平均名次升序；平局按总分、名称、ID。
- `Z_SCORE`（默认）：逐槽位用总体标准差标准化 `z=(x-μ)/σ`（σ=0 时 z=0），取平均 z 降序；平局按总分、名称、ID。默认选 Z-Score 的理由：消除不同谱面分数量级差异，比总分更能抵抗单图碾压，比平均名次保留了差距信息。
- `GET /seeding` 只计算不写库；`POST /seeding/generate` 清空并写入 `seed_value=1..N`。
- mp 导入：按 `beatmap_id` 匹配槽位（同谱面多槽位时按 mods 选择），按 `osu_user_id` 匹配 entrant（战队累加 ACTIVE 成员分数）；不在图池的局计为暖场；同槽位后出现的成绩覆盖先前成绩；未匹配玩家 ID 在摘要中列出。

## 7. 淘汰赛与前置赛制（小组赛 / 瑞士轮）

- **小组循环赛（`GroupStagePlanner` / `GroupStandingsCalculator`）**：支持蛇形/随机/手动分组与圆桌法单循环（同轮次跨组递增 `match_number`）；支持双图池切换（`NONE` / `SLOT_PARITY` / `ROUND_SPLIT`）、MP5 决胜局 `2:1` 计分与 7 条递归胜负关系 + 共同谱面平均分破平。
- 破平只在同一个未决同分组跨越 WB、LB 或 OUT 时阻止晋级。生成淘汰赛后锁定人工顺位。
- 瑞士轮限 4–256 个席位。首轮分桶模式按上下半区对应顺位配对，固定轮次模式按首尾配对。奇数席位由末位轮空。
- 从第二轮起，全部活跃选手在同一张一般图上求最小权完美匹配。优化目标依次是最少重赛、最少胜差大于 1 的对局、最少跨战绩对局、最小总胜差。奇数人时增加轮空顶点，仅连接未轮空者，所有人都已轮空时才放开。以上目标相同时优先让排名靠后者轮空，同战绩内偏好首尾配对，跨战绩偏好排名相近的两人。无法避免的重赛写入比赛备注。
- 设实际对局数为 P，最大胜差为 D。跨战绩、胜差大于 1、重赛的单位代价依次为 C = P×D+1、W = (P+1)×C、R = (P+1)×W，各级都大于整轮所有低优先级项的总和。轮空顺位与对局排名的代价分别按 1/256 和 1/256³ 计，二者总和小于 1。
- 配对请求在短事务中读取赛事阶段、配置、名单、人工顺位和历史对局。在 Spring 挂起事务后计算排名与配对。写回前先锁定赛事行，重新鉴权并核对全部输入，发现变化返回 409，整轮一起落库。开发环境播种保留其外层事务。
- **瑞士轮赛（`SwissPlanner` / `SwissStandingsCalculator`）**：统一支持 `WIN_LOSS_BUCKET`（如 CS Major / MP5 Xronicle 3胜晋级/3败淘汰）与 `FIXED_ROUNDS`（如 MP5 S21 固定轮次），使用 JGraphT 的 KolmogorovWeightedPerfectMatching（Blossom V）求解，`pool1_until_round` 自动切换 `SWISS_1`/`SWISS_2` 图池；6 级排名依次为胜场 → 布赫霍尔茨 → SB 分 → 击败对手最高排名 → 对手最高排名 → 人工仲裁。
- **分池双败淘汰赛（`SPLIT_DOUBLE_ELIMINATION`）**：`BracketPlan.buildSplitDoubleElim(wbEntrants, lbEntrants)` 支持由前置赛段直接注入胜者组与败者组席位，并与 `grandFinalResetEnabled=false` 配合实现单场决胜总决赛。淘汰赛重建仅操作淘汰赛区块，完整保留前置赛段对阵。
- `BracketPlan` 是**无副作用的纯函数**，便于单测：输入按种子排序的 entrant ID，输出带连线的比赛计划。
- 规模 = 不小于人数的最小 2 的幂（双败至少 4，上限 256）；种子按标准折叠顺序排位（8 人：`1-8, 4-5, 2-7, 3-6`），保证高种子最晚相遇。
- 轮空（BYE）显式建模并在生成时自动晋级；双败中 WB 首轮的轮空会在败者组产生对应轮空，直至无可自动推进的比赛。
- 双败连线：WB 第 1 轮负者两两进入 LB 第 1 轮；WB 第 r 轮（r≥2）负者进入 LB 第 2(r−1) 轮第 2 席；LB 奇数轮胜者进入下一偶数轮第 1 席；WB 冠军与 LB 冠军进入总决赛。若败者组冠军赢下总决赛首场，自动创建 `GRAND_FINAL_RESET`。
- 赛段与图池：按轮数自动创建 `RO256…QF/SF/FINALS`（双败另建 `GF`），败者组各轮复用对应胜者组赛段的图池，使"图池按赛段配置"与对阵自然对应。
- 重建保护：已有对阵时需 `force=true`，且只有在没有任何真实比赛开始/结束时才允许重建（轮空自动完成不算）。

### 7.1 mp 导入与裁判复核

| 情况 | 自动分类 | 裁判动作 |
| --- | --- | --- |
| 谱面不在本轮图池 / 无参赛选手成绩 | `WARMUP`（不计分） | 可改为 ACTIVE |
| 同一槽位再次出现 | 先前局改为 `REPLAYED`，新局生效 | 可恢复/调整 |
| 有人 `pass=false`、一方无成绩或 0 分 | `DISCONNECT_REVIEW`（阻塞 finalize） | 裁定为 ACTIVE（保留/改分/指定胜者）或 VOID |
| 平分 | `ACTIVE` 但无胜者（阻塞 finalize） | 指定胜者 |

重复导入按 osu! `game id` 幂等跳过。复核备注只对 Staff 可见。

## 8. osu! API 客户端治理（`OsuApiClient`）

- 用户态与服务态隔离：用户 token 仅用于 `/me/osu`；公共数据使用 `client_credentials`（`scope=public`），token 缓存并**提前刷新**（寿命的 10%，1–60 秒）。
- 出站限流：最小请求间隔 + 每分钟滑动窗口上限（`min-interval-ms`、`max-requests-per-minute`）。
- 超时：连接/读取超时 `tourney.osu.timeout`（默认 5s）。
- 重试：429（遵循 `Retry-After`，上限 2s）、5xx、网络错误有限重试；4xx 不重试；401 时作废服务 token。
- 谱面元数据使用 Caffeine 写后过期缓存（默认 300s），按响应和键的字符数估算权重，最大 16 MiB。同键并发合并加载，`metadataCacheStats()` 返回条目数、权重、命中率及逐出量。图池补全、房间加图和自选图均先短事务鉴权，事务外请求 osu!，再在写事务里复核。每次 MP 导入重新拉取事件分页，写入前在事务内重新校验权限与比赛状态。
- 降级：未配置凭据时快速失败为 503 `OSU_API_NOT_CONFIGURED`；限流/上游错误为 502，前端提示手工录入；所有手工录入路径不依赖外部 API。

## 9. 测试与验收策略

| 层级 | 内容 |
| --- | --- |
| 纯单元 | `BracketPlanTest`（折叠顺序、单/双败连线、轮空传播、边界） |
| 客户端桩 | `OsuApiClientTest`：进程内 HTTP 桩覆盖正常解析、token 缓存与提前刷新、429 重试/耗尽、5xx、畸形 JSON、网络不可达、未配置 |
| 持久化 | `MigrationAndMapperTest`：Flyway 版本、Mapper 往返、唯一/检查约束、级联删除 |
| API 集成 | `OsuLoginTest`、`DevProfileAuthTest`、`TournamentApiTest`（36 条生命周期边全覆盖）、`RegistrationAndTeamApiTest`、`MappoolAndQualifierApiTest`（三种公式手算对照）、`BracketApiTest`（双败打穿含重置赛）、`MpImportApiTest` |
| 真库冒烟 | dev profile 连接本机 MySQL 8.0.46 启动、Flyway 迁移、演示数据播种，并用脚本跑 31 项端到端 API 检查 |
| 前端 | `npm run build`；`e2e/accept.cjs`（playwright-core + 系统 Chrome）对生产构建跑公开浏览、Staff 管理、裁判录入三组场景，覆盖桌面/移动、明暗主题，并检查 console error、未处理 API 错误、横向溢出 |

默认测试库为 H2 内存库的 MySQL 模式，使用与应用相同的 Flyway 脚本。常规接口测试回滚事务。并发晋级测试使用独立事务提交并清理赛事，可在隔离的 MySQL 测试库复核。

## 10. 借鉴 OCLR-website 的取舍

参考项目：[OCLR-dev/OCLR-website](https://github.com/OCLR-dev/OCLR-website)（MIT License, Copyright (c) 2026 Emik）。仅借鉴产品域与流程，**未复制任何源码、样式或美术资产**。

**借鉴**
- 公开观赛区与 Staff 后台分区；草稿/已发布双态与发布门控，公开 DTO 不泄露私有备注。
- 不可信的 mp 导入 + 人工复核裁定（暖场、重开、掉线）的思路，以及"排除局保留原因"。
- 职能角色与能力矩阵分离、赛事级授权、前后端双重校验。
- OBS 视图作为独立只读页面，固定 16:9、透明背景、失败时保持上一帧。
- 测试分层：纯规则单测、真库集成、核心流程 E2E 按"浏览 / Staff 管理 / 裁判录入"拆分。

**不照搬**
- 技术栈（Next.js / Drizzle / PostgreSQL / Tailwind）——本项目保持 Spring Boot + MyBatis + Sa-Token + Vue 3 + Element Plus。
- 选秀（Draft）流程作为可选赛制 `TEAM_DRAFT` 实现（Snake Draft，支持资格赛前/后两种时机）。
- OCLR 品牌、季节主题、吉祥物与 LGPL/Apache 许可的依赖代码；视觉系统为原创的 "INK & FLOODLIGHT"。
- 其更重的乐观锁/幂等收据/审计事件体系：当前版本未实现（见 §11）。

## 11. 已知限制与后续工作

- **并发**：未实现乐观锁/版本号；默认一场比赛由一名裁判操作。多人同时编辑同一对象时以最后写入为准。
- **审计日志**：审核与裁定记录了操作者与时间，但没有独立的审计事件表。
- **赛程改期申请、选手空闲时间表**：未实现；小组赛、瑞士轮、分池双败（V4）与吃鸡缩圈赛 `BATTLE_ROYALE`（V5）均已落地。
- **TEAM_DRAFT**：已实现蛇形选秀（Snake Draft），支持 `CAPTAIN` / `COACH` 双模式、`BEFORE_QUALIFIERS` / `AFTER_QUALIFIERS` 两种时机、自选/主办代选/撤销/重置/锁定与场上队长切换；线性与拍卖选秀模式尚未实现。
- **OBS 实时性**：前端 5s 轮询，未做 SSE/WebSocket 推送。
- **会话与 OAuth state 存储**：默认单节点内存；多节点需切换 Redis（Sa-Token 会话）并把 state 存储迁移到共享存储。
- **真实 osu! OAuth / API v2**：代码路径已用桩完整测试，但未使用真实凭据联调（需配置 `OSU_CLIENT_ID/SECRET` 与回调地址）。
