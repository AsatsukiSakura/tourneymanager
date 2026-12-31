# Tourney Manager

通用 osu! 赛事管理系统：支持 **1v1 个人赛**、**自由组队战队赛**、**蛇形选秀战队赛（`TEAM_DRAFT`）** 与 **吃鸡缩圈赛（`BATTLE_ROYALE`）**，覆盖报名审核与名单公示、赛段图池、资格赛与 Seeding、小组赛/瑞士轮、单败/双败/分池双败淘汰赛、多房间吃鸡缩圈、裁判复核与 OBS 直播视图。

- 后端：Java 17 · Spring Boot 3.5 · MyBatis · Sa-Token · Flyway · MySQL 8
- 前端：Vue 3 · Element Plus · Vite · vue-router · Pinia（独立构建）
- 文档：[架构设计](docs/architecture/DESIGN.md) · [API 契约](docs/architecture/API_CONTRACT.md) · [前端设计方向](docs/architecture/FRONTEND_DESIGN.md)

## 功能一览

| 模块 | 能力 |
| --- | --- |
| 认证与权限 | osu! OAuth 登录（一次性 state 防 CSRF）、Sa-Token HttpOnly 会话、赛事级角色 HOST / ADMIN / MAPPOOLER / REFEREE / STREAMER / COMMENTATOR、派生 PLAYER、系统超管 |
| 赛事生命周期 | DRAFT → REGISTRATION → QUALIFIERS → BRACKET → COMPLETED / ARCHIVED（归档只读） |
| 报名 | 个人赛 Rank / BWS 区间校验、通过 / 候补 / 拒绝 / 退赛；战队赛队长建队、邀请、入队申请、人数上下限、整队审核；选秀赛个人报名（支持勾选志愿队长）、审核进入选秀池；教练报名通道（无 Rank/BWS 限制，与选手/队伍身份互斥 `409 ROLE_CONFLICT`），传统战队赛支持双向邀请/申请绑定、Staff 指派与随机抽签配对 |
| 选秀 | 蛇形选秀（Snake Draft），支持队长选秀（`CAPTAIN`）与教练选秀（`COACH`，非参赛教练选人、首签自动成为场上队长并可随时切换 `playing-captain`）双模式、资格赛前/后两种时机、顺位排序（手动/Rank/BWS/资格赛种子/报名顺序/随机）、回合自助选人 + 主办代选/撤销/重置、公开选秀看板（5 秒轮询）与锁定成队（资格赛后模式自动按平均个人种子计算战队种子并冻结个人资格赛成绩） |
| 图池 | 按赛段（Qualifiers … GF）配置 NM/HD/HR/DT/FM/TB 槽位，谱面 ID 拉取元数据或手工录入，未发布图池仅 HOST/ADMIN/MAPPOOLER 可见 |
| 资格赛 | 场次管理、手工录入、mp link 导入（战队成员分数累加）、Z-Score / 平均排名 / 总分三种 Seeding |
| 淘汰赛 | 单败 / 双败 / 分池双败（`SPLIT_DOUBLE_ELIMINATION`，支持关闭总决赛 Reset）生成、轮空自动晋级、败者组落位、Ban/Pick、mp 导入与异常局复核（暖场 / 重开 / 掉线） |
| 前置赛制 | 小组单循环（`GROUP_STAGE`：蛇形/随机/手动分组、双图池轮换 `SLOT_PARITY`/`ROUND_SPLIT`、决胜局 `2:1` 计分、7 条递归胜负关系与共同图池均分破平）与统一瑞士轮（`SWISS`：`WIN_LOSS_BUCKET` 3胜/3败分桶 & `FIXED_ROUNDS` 固定轮次、4–256 个席位、整轮最小权完美匹配优先避免重赛并减少跨战绩对局、6 级布赫霍尔茨/SB 排名） |
| 吃鸡缩圈赛 | `BATTLE_ROYALE`（复刻 MP5 2025/2026 PUBG 规则）：多房间 PP 分档、暗选图（未抽出对公开隐藏）+ 房主固定图与压轴图锁定、固定/奖励 Mod 倍率（×1.5）与 EZ/EZHD 倍率（×1.5）累乘取整、2–15 人双版缩圈表（`CLASSIC_2025`/`SUMMER_2026`）、2025/2026 计分公式切换、Z 分数和破平与 Supporter 抽奖权重 |
| 观赛 | 公开赛事站、名单、图池、榜单、可视化对阵树、比赛详情、OBS 直播叠加页、明暗主题 |

## 环境要求

- JDK 17+（编译目标为 Java 17）
- MySQL 8.0.19+（迁移依赖 DROP CONSTRAINT 和 CHECK 约束），或 Docker
- Node.js 20+ 与 npm（仅前端）
- 可选：Caddy 2（生产反代）

## 1. 启动数据库

**方式 A：Docker**

```powershell
docker compose up -d mysql
```

默认创建数据库 `tourney_manager` 与用户 `tourney`。**必须先设置 `DB_PASSWORD`**（无默认值，未设置时 compose 启动失败、后端启动报错），可同时覆盖 `DB_NAME`、`DB_USERNAME`、`MYSQL_ROOT_PASSWORD`：

```powershell
$env:DB_PASSWORD = "<your-strong-password>"
docker compose up -d mysql
```

**方式 B：已有 MySQL 8**

```sql
CREATE DATABASE tourney_manager CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'tourney'@'localhost' IDENTIFIED BY '<your-strong-password>';
GRANT ALL PRIVILEGES ON tourney_manager.* TO 'tourney'@'localhost';
```

表结构由 Flyway 在后端启动时自动创建与升级（`src/main/resources/db/migration`），无需手工建表。

## 2. 环境变量

完整清单见 [.env.example](.env.example)。常用项：

| 变量 | 默认值 | 用途 |
| --- | --- | --- |
| `PORT` / `SERVER_ADDRESS` | `8080` / `127.0.0.1` | 后端监听地址 |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | 本机 `tourney_manager` / `tourney` / **无默认值，必须设置** | MySQL 连接 |
| `OSU_CLIENT_ID` / `OSU_CLIENT_SECRET` | 空 | osu! OAuth 应用凭据；为空时 osu! 登录与 API 拉取不可用（返回 503），手工录入不受影响 |
| `OSU_REDIRECT_URI` | `http://127.0.0.1:8080/api/auth/osu/callback` | 必须与 osu! 应用中登记的回调地址一致 |
| `FRONTEND_BASE_URL` | `http://127.0.0.1:5173` | OAuth 回调后跳回的前端地址 |
| `OSU_ADMIN_IDS` | 空 | 系统超管 osu! ID（逗号分隔）；仍兼容旧变量 `OSU_STAFF_IDS` |
| `SA_TOKEN_COOKIE_SECURE` | `false` | HTTPS 部署时设为 `true` |

PowerShell 示例：

```powershell
$env:OSU_CLIENT_ID = '12345'
```

## 3. 运行后端

开发 / 演示（启用 dev 快捷登录并自动播种演示数据）：

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

或先打包再运行：

```powershell
.\mvnw.cmd -DskipTests package
```

```powershell
java -jar .\target\tourney-manager-1.0.0.jar --spring.profiles.active=dev
```

生产运行时**不要**激活 `dev` profile：快捷登录路由与演示数据只在 `dev` profile 下注册。健康检查：`GET /api/health`。

### dev 快捷登录与演示数据

激活 `dev` 后，登录页会出现演示账号列表（`GET /api/auth/dev/accounts`，`POST /api/auth/dev/login`）。首次启动会播种（幂等，已有数据时跳过）：

| 赛事 | 状态 | 内容 |
| --- | --- | --- |
| Winter Star Cup 2026 | BRACKET | 8 人个人赛、已发布资格赛图池与成绩、Z-Score 种子、双败对阵；1 场已结束，1 场进行中且含待复核掉线局 |
| Spring Team Clash | REGISTRATION | 2–3 人战队赛（已启用教练 `coachEnabled=true`）：1 支已通过（已绑定教练 `CoachRen`）、1 支待审核（含入队申请）、1 支草稿（含待接受邀请）；教练池含 `CoachKira`（已通过未绑定）与 `CoachSaki`（待审核） |
| Summer Snake Draft 2026 | QUALIFIERS | 2–3 人资格赛后蛇形选秀演示（`draftMode=CAPTAIN`）：8 名选手已完成个人资格赛与种子生成，2 位队长已任命并进入 LIVE（第 1 顺位已选，轮到 Haru / 2002） |
| Autumn Coach Draft 2026 | REGISTRATION | 2–3 人资格赛前教练选秀演示（`draftMode=COACH`, `coachEnabled=true`）：6 名已通过选手、2 位已通过教练（`CoachRen` / `Crimson Tactics [CRM]`、`CoachKira` / `Emerald Mind [EMR]`），已进入 LIVE 并完成第 1 顺位（`AoiSora` 为场上队长，轮到 `CoachKira`） |
| MP5 S24 Group Clash | BRACKET | 10 人小组单循环（2×5、`SLOT_PARITY` 双图池、含 5-4 决胜局 `2:1` 计分）已完赛（20/20），并生成 8 人分池双败（`SPLIT_DOUBLE_ELIMINATION`，`grandFinalResetEnabled=false`）对阵 |
| MP5 Xronicle Major 2026 | BRACKET | 16 人瑞士轮（`WIN_LOSS_BUCKET` 3胜/3败，R1–R2 图池 1 / R3–R5 图池 2）：R1–R3 已完赛，R4 进行中，展示 3-0/2-1/1-2/0-3 分桶与布赫霍尔茨排名 |
| MP5 2026 暑期吃鸡赛 | BRACKET | 14 人 `BATTLE_ROYALE` 演示：Room A（8 人 `LIVE` R3/5，含未揭示暗选图与 `×1.5`/`×2.25` 倍率得分）与 Room B（6 人 `COMPLETED` 5 轮 11 局，压轴图收官、冠军与抽奖权重） |
| Autumn Taiko Sprint 2025 | ARCHIVED | 历史归档只读示例 |

| osu! ID | 账号 | 角色（前两个赛事） |
| --- | --- | --- |
| 1001 | DemoHost | HOST |
| 1002 | DemoAdmin | ADMIN |
| 1003 | DemoMappooler | MAPPOOLER |
| 1004 | DemoReferee | REFEREE |
| 1005 / 1006 | DemoStreamer / DemoCommentator | STREAMER / COMMENTATOR |
| 2001–2008 | AoiSora … Nagi | 选手 |
| 3001 / 3002 / 3003 | CoachRen / CoachKira / CoachSaki | 教练（`Spring Team Clash`、`Autumn Coach Draft 2026`） |

演示谱面元数据为虚构数据。可设 `DEV_SEED_DEMO=false` 关闭播种。

### 真实 osu! 登录

1. 在 osu! 账号设置的 OAuth 页面新建应用，回调地址填 `OSU_REDIRECT_URI`。
2. 设置 `OSU_CLIENT_ID`、`OSU_CLIENT_SECRET`、`FRONTEND_BASE_URL` 后启动后端。
3. 登录时后端生成一次性 `state` 并写入 HttpOnly Cookie，回调时校验后才以 `code` 换取 token，随后同步 `/api/v2/me/osu` 档案并创建 Sa-Token 会话。

同一组凭据也用于服务端 `client_credentials` 调用（谱面元数据、多人房间记录），带 token 缓存、限流、超时和重试。谱面元数据使用短期缓存，多人房间记录在导入时重新拉取。

## 4. 运行前端

```powershell
cd frontend
npm install
npm run dev
```

打开 <http://127.0.0.1:5173>。Vite 把 `/api` 代理到 `http://127.0.0.1:8080`；后端在其他端口时，启动前设置环境变量 `VITE_API_PROXY_TARGET`（例如 `$env:VITE_API_PROXY_TARGET = 'http://127.0.0.1:18080'`）。

生产构建：

```powershell
npm run build
```

生产构建会先用 Vue TypeScript 编译器检查源码和模板。可单独运行 `npm run typecheck`。

产物位于 `frontend/dist`，不打包进后端 JAR。

### ICPC 升级说明

升级前备份数据库并同步发布前后端。Flyway V10 为已开赛赛事从当前有效队伍及有提交的队伍回填开赛名单，旧库中已退赛且从未提交的队伍缺少可靠的开赛证据，需要主办方按历史记录核对。重置比赛需先查询 `GET /icpc/reset-preview` 并在确认后原样提交结果。旧版客户端无法直接重置。详见 [API 契约](docs/architecture/API_CONTRACT.md#86-icpc-团队图池马拉松icpc)。

## 5. 测试

[验证工作流](.github/workflows/verify.yml) 包括 H2、MySQL、前端单元和组件测试、四语校验、生产构建与浏览器验收。前端使用 Node 24。

```powershell
npm ci --prefix frontend
npm test --prefix frontend
npm run i18n:check --prefix frontend
npm run build --prefix frontend
```

```powershell
.\mvnw.cmd verify
```

- 默认使用 H2（MySQL 兼容模式）和应用共用的 Flyway 迁移。osu! OAuth 和 API 使用进程内 HTTP 桩。
- 验证并发写入时，可将 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_DRIVER_CLASS_NAME`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` 指向独立的 MySQL 8 测试库，再运行 `.\mvnw.cmd "-Dtest=BracketConcurrencyTest,TournamentWriteConcurrencyTest" test`。这些测试使用独立连接并提交事务，请勿连接业务库。
- `LegacyMigrationTest` 默认使用单独的 H2 库。可设置 `TOURNEY_EMPTY_UPGRADE_TEST_URL` 指向另一个专用的空 MySQL 库，配合上述测试账号验证 V3 → V5 → V9 → V10。升级前应备份旧库，升级后请在房间管理页核对并补录标记为 `LEGACY` 的 PP。
- 覆盖：状态机全部合法/非法边、Sa-Token 登录与 OAuth `state` 防伪、RBAC 越权拦截、MyBatis Mapper 与数据库约束、双败晋级/落位/重置赛、三种 Seeding 公式、osu! API 客户端（正常 / 429 / 5xx / 超时 / 未配置）、mp 导入分类。
- 如果本机 Maven 设置了自定义本地仓库或镜像，可传入：`.\mvnw.cmd -s <path\to\settings.xml> verify`。

### 浏览器验收与 API 冒烟（`e2e/`）

`e2e/` 用 playwright-core 驱动本机已安装的 Chrome / Edge（不下载浏览器），按 OCLR 的思路拆成三组场景：

| 套件 | 内容 |
| --- | --- |
| `public` | 赛事大厅、个人赛/战队赛各分页、比赛详情、登录页、OBS 叠加、404、控制台登录拦截、明暗主题切换（桌面 + 移动 × 明 + 暗） |
| `staff` | 桌面：接受邀请、申请入队并撤回、队长提交审核、主办审核通过、创建赛事、生命周期流转、授予裁判、添加赛段与图池槽位、个人报名与审核、非 Staff 被拒；移动：所有控制台页面只读巡检 |
| `referee` | 开始比赛、录入 Ban/Pick、裁定掉线局、添加对局、结束比赛并校验晋级 |

`accept.cjs` 将 console error 和 warning、未捕获异常、非取消的关键请求失败及 API 错误响应判为失败。页面检查还覆盖横向溢出及异常占位文字。`icpc.cjs` 单独模拟公开预览 503，验证重试后的分数遮蔽和重置取消。请求超时、取消和认证恢复由 Vitest 覆盖。

```powershell
cd e2e
npm install
```

先以 dev profile 启动后端（全新数据库），构建前端后用 `npx vite preview --port 4173` 提供产物，再运行：

```powershell
node icpc.cjs http://127.0.0.1:4173
node audit.cjs http://127.0.0.1:4173
node accept.cjs http://127.0.0.1:4173 ./out
```

`staff` 与 `referee` 会修改演示数据，重复运行前请重建数据库。浏览器路径可用 `PW_EXECUTABLE` 指定。API 冒烟：`node api-smoke.mjs http://127.0.0.1:8080`（同样需要全新演示数据）。

## 6. 部署（Caddy）

[deploy/Caddyfile](deploy/Caddyfile) 把 `/api/*` 反代到后端，其余路径由 `frontend/dist` 提供并回退到 `index.html`：

```powershell
$env:SITE_ADDRESS = 'tourney.example.com'
```

```powershell
caddy run --config deploy/Caddyfile
```

生产后端建议：`SERVER_ADDRESS=127.0.0.1`（只让 Caddy 访问）、`SA_TOKEN_COOKIE_SECURE=true`、`FRONTEND_BASE_URL` 与 `OSU_REDIRECT_URI` 使用正式 HTTPS 域名。

### 切换 Redis 会话存储（多节点）

默认 Sa-Token 会话保存在进程内存，适合单节点。多节点时在 `pom.xml` 加入 `cn.dev33:sa-token-redis-jackson` 与 `spring-boot-starter-data-redis`，并配置 `spring.data.redis.host/port/password`，Sa-Token 会自动改用 Redis，业务代码无需修改。OAuth `state` 存储同为单节点内存，多节点需一并迁移到共享存储（见 DESIGN.md §11）。

## 7. 项目结构

```text
src/main/java/com/tourneymanager/
  auth/          Sa-Token 会话、osu! OAuth、赛事级 RBAC
  user/          用户档案
  tournament/    赛事、生命周期、Staff 角色
  registration/  个人报名、参赛席位（entrant）、名单公示
  coach/         教练报名通道、队伍教练双向匹配、指派与随机抽签
  team/          战队、邀请、入队申请
  draft/         蛇形选秀（队长 / 教练双模式）
  mappool/       赛段、图池、槽位
  qualifier/     资格赛场次、成绩、mp 导入、Seeding
  bracket/       对阵生成、比赛状态机、复核、B/P、OBS 快照
  osu/           osu! API v2 客户端
  dev/           dev profile 快捷登录与演示数据
  common/        统一错误、分页、严格 JSON
src/main/resources/db/migration/   Flyway 迁移
src/test/java/                     集成与单元测试
e2e/                               浏览器验收与 API 冒烟脚本
frontend/                          Vue 3 前端
deploy/Caddyfile                   反向代理
docker-compose.yml                 MySQL 8
docs/architecture/                 设计与接口文档
```

## 8. 已知限制

详见 [DESIGN.md §11](docs/architecture/DESIGN.md)：未实现乐观锁与审计事件表、改期申请与小组循环赛、拍卖/线性选秀模式；OBS 与选秀看板为 5 秒轮询；真实 osu! OAuth / API 需配置凭据后联调。

## 旧项目备份

MVP 重建前的旧项目备份位于主工作目录 `.local-backups/before-rebuild-20261113/`，可能包含密钥，已加入 `.gitignore`，请勿上传或共享。本项目不读取该备份，也不迁移旧 H2 / SQLite 数据。
