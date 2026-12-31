# Tourney Manager API 契约（v1）

基础前缀：`/api`。除特别说明外，请求与响应均为 `application/json; charset=UTF-8`。
时间字段为 Asia/Shanghai（UTC+8）本地时间，格式 `YYYY-MM-DDTHH:mm:ss`；日期为 `YYYY-MM-DD`。

## 1. 通用约定

### 1.1 认证与会话

- 登录态使用 Sa-Token，Cookie 名 `satoken`，`HttpOnly`、`SameSite=Lax`、`Path=/`。
- 同时接受 `satoken` 请求头（便于脚本/测试）。
- 匿名请求始终可以访问公开只读资源；写操作和未公开资源由后端鉴权，前端隐藏按钮不构成安全边界。
- `GET /api/auth/me` 始终返回 200（未登录时 `authenticated:false`）。

### 1.2 统一错误结构

```json
{
  "timestamp": "2026-12-23T20:00:00Z",
  "status": 409,
  "code": "INVALID_STATUS_TRANSITION",
  "message": "赛事状态不能从 DRAFT 变更为 BRACKET",
  "path": "/api/tournaments/1/status",
  "errors": [{"field": "name", "code": "FIELD_REQUIRED", "message": "请填写赛事名称"}]
}
```

- `errors` 仅在参数校验失败时出现。字段错误码为 FIELD_REQUIRED、FIELD_LENGTH、FIELD_RANGE 或 FIELD_INVALID。
- 常见状态码：`400` 校验/输入错误，`401` 未登录，`403` 无权限/未发布图池，`404` 资源不存在（草稿赛事对非 Staff 也按 404 处理），`409` 状态冲突/重复，`415` 媒体类型错误，`502`/`503` osu! 上游错误。

### 1.3 分页结构

```json
{"items": [], "page": 1, "size": 12, "total": 0, "totalPages": 0}
```

`page` 从 1 开始；`size` 超出上限时会被截断。

### 1.4 枚举

- `Ruleset`: `OSU | TAIKO | CATCH | MANIA`
- `TournamentFormat`: `SOLO_1V1 | TEAM_PREMADE | TEAM_DRAFT | BATTLE_ROYALE | ICPC`
- `IcpcStatus`: `SETUP | LIVE | COMPLETED`
- `IcpcAttemptStatus`: `VALID | VIOLATION_MULTI_PLAYER | OUT_OF_WINDOW | VOID`
- `IcpcAttemptSource`: `MP_IMPORT | MANUAL`
- `IcpcCellStatus`: `FIRST_BLOOD | SOLVED | FROZEN_PENDING | PARTIAL | ATTEMPTED | UNATTEMPTED`
- `IcpcAttemptOutcome`: `PASS | NEAR_MISS | FAILED_PENALTY | REDUNDANT | VIOLATION_MULTI_PLAYER | OUT_OF_WINDOW | VOID | FROZEN`
- `BrScoringFormula`: `MP5_2025 | MP5_2026`
- `BrFlowPreset`: `CLASSIC_2025 | SUMMER_2026`
- `BrRoomStatus`: `SETUP | LIVE | COMPLETED`
- `BrPlayerStatus`: `ALIVE | ELIMINATED | NO_SHOW | WINNER`
- `BrMapSource`: `HOST_FIXED | SELF_PICK`
- `BrGameStatus`: `PENDING | COMPLETED | VOID`
- `DraftTiming`: `BEFORE_QUALIFIERS | AFTER_QUALIFIERS`（仅 `TEAM_DRAFT` 赛事使用，离开 `DRAFT` 阶段后锁定）
- `DraftMode`: `CAPTAIN | COACH`（仅 `TEAM_DRAFT` 赛事使用，缺省 `CAPTAIN`，离开 `DRAFT` 阶段后锁定）
- `DraftStatus`: `SETUP | LIVE | COMPLETED | FINALIZED`
- `DraftOrderSort`: `RANK_ASC | RANK_DESC | BWS_ASC | BWS_DESC | QUALIFIER_SEED_ASC | QUALIFIER_SEED_DESC | REGISTERED_ASC | RANDOM`（`COACH` 模式仅允许 `RANK_ASC | RANK_DESC | REGISTERED_ASC | RANDOM`）
- `CoachProposalDirection`: `TEAM_INVITE | COACH_APPLY`
- `TournamentStatus`: `DRAFT | REGISTRATION | QUALIFIERS | BRACKET | COMPLETED | ARCHIVED`
- `SeedingMethod`: `Z_SCORE | AVG_RANK | TOTAL_SCORE`
- `BracketType`: `SINGLE_ELIMINATION | DOUBLE_ELIMINATION | SPLIT_DOUBLE_ELIMINATION`
- `PrelimFormat`: `NONE | GROUP_STAGE | SWISS`
- `PrelimStageStatus`: `SETUP | LIVE | COMPLETED`
- `DualMappoolMode`: `NONE | SLOT_PARITY | ROUND_SPLIT`
- `SwissMode`: `WIN_LOSS_BUCKET | FIXED_ROUNDS`
- `SwissEntrantStatus`: `ACTIVE | ADVANCED | ELIMINATED`
- `QualificationZone`: `WB | LB | OUT`
- `GroupAssignMode`: `SNAKE_SEED | RANDOM | MANUAL`
- `StaffRole`: `HOST | ADMIN | MAPPOOLER | REFEREE | STREAMER | COMMENTATOR`
- `RegistrationStatus`: `PENDING | APPROVED | WAITLISTED | REJECTED | WITHDRAWN`
- `TeamStatus`: `DRAFT | PENDING | APPROVED | WAITLISTED | REJECTED | WITHDRAWN`
- `TeamMemberStatus`: `ACTIVE | INVITED | REMOVED`；`TeamMemberRole`: `CAPTAIN | MEMBER`
- `JoinRequestStatus`: `PENDING | APPROVED | REJECTED | CANCELLED`
- `StageType`: `QUALIFIERS | GROUP_1 | GROUP_2 | SWISS_1 | SWISS_2 | RO256 | RO128 | RO64 | RO32 | RO16 | QF | SF | FINALS | GF`
- `SlotCategory`: `NM | HD | HR | DT | FM | TB`
- `QualifierSessionStatus`: `SCHEDULED | LIVE | COMPLETED | VOID`
- `BracketSection`: `GROUP | SWISS | WINNERS | LOSERS | GRAND_FINAL | GRAND_FINAL_RESET`
- `MatchStatus`: `SCHEDULED | LIVE | COMPLETED | FORFEIT`
- `GameStatus`: `ACTIVE | WARMUP | REPLAYED | DISCONNECT_REVIEW | VOID`
- `BanPickPhase`: `BAN | PICK`

严格 Jackson 配置沿用并加强 MVP：未知字段、浮点转整数、数字/布尔强转字符串、**字符串强转数字/布尔**（如 `"1001"`）、数字枚举值都会返回 400。查询参数不受影响。

## 2. 认证（Auth）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/auth/me` | 当前登录态 |
| GET | `/api/auth/osu/login` | 302 跳转 osu! OAuth 授权页，并写入一次性 `osu_oauth_state` HttpOnly Cookie |
| GET | `/api/auth/osu/callback?code=&state=` | 校验 state + Cookie + 一次性存储，换取 token、同步用户、`StpUtil.login`，302 至前端 `/auth/callback` |
| POST | `/api/auth/logout` | 幂等注销并清理 Cookie |
| GET | `/api/auth/dev/accounts` | 仅 `dev` profile：演示账号列表 |
| POST | `/api/auth/dev/login` | 仅 `dev` profile：快速登录 `{osuUserId, username?}` |

非 `dev` profile 下 `/api/auth/dev/*` 路由根本不存在（404）。匿名 `GET /api/auth/me` 不返回 `user` 字段。

`GET /api/auth/me` 响应：

```json
{
  "authenticated": true,
  "user": {"id": 1, "osuUserId": 1001, "username": "DemoHost", "avatarUrl": null, "countryCode": null, "pp": null, "globalRank": null},
  "superAdmin": false,
  "staffRoles": [{"tournamentId": 1, "role": "HOST"}],
  "devAuthEnabled": true,
  "osuLoginConfigured": false
}
```

- `devAuthEnabled` 仅当显式激活 `dev` profile 且 Dev 控制器存在时为 true；生产默认 false。
- 未配置 `OSU_CLIENT_ID/SECRET` 时 `osuLoginConfigured=false`，`/api/auth/osu/login` 返回 503 `OSU_API_NOT_CONFIGURED`。
- OAuth 回调 state 不匹配、过期、重复使用或缺少 Cookie 时返回 400 `INVALID_OAUTH_STATE`；上游错误会 302 至 `/auth/callback?status=error&code=...&message=...`。
- 超管兜底：`OSU_ADMIN_IDS`，兼容旧 `OSU_STAFF_IDS`（逗号分隔 osu! 用户 ID）。

`GET /api/auth/dev/accounts` 响应项：

```json
{"osuUserId": 1001, "username": "DemoHost", "staffRole": "HOST", "label": "赛事主办", "tournamentId": 1}
```

`POST /api/auth/dev/login` 请求 `{"osuUserId":1001,"username":"DemoHost"}`；响应 `{"authenticated":true,"user":{...}}` 并设置 `satoken` Cookie。

## 3. 赛事与 Staff 角色

### 3.1 赛事列表

`GET /api/tournaments?page=1&size=12&status=&ruleset=&format=&q=&mine=false&sort=createdAt,desc`

- 默认仅返回非 `DRAFT` 赛事；`mine=true` 需要登录，返回当前用户创建或担任 Staff 的赛事（超管返回全部，含草稿）。
- 排序白名单：`createdAt|startDate|name`，方向 `asc|desc`；非法排序字段回退默认。
- 响应 `PageResponse<TournamentSummary>`：

```json
{
  "id": 1, "name": "Winter Star Cup", "ruleset": "OSU", "format": "SOLO_1V1", "status": "BRACKET",
  "startDate": "2026-12-20", "description": "...", "creatorName": "DemoHost",
  "entrantCount": 8, "registrationCount": 8, "approvedTeamCount": 0,
  "createdAt": "2026-12-01T10:00:00"
}
```

### 3.2 赛事详情 / 创建 / 更新

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/tournaments/{id}` | 公开（草稿仅创建者/Staff/超管） | 详情，含种子过期标志 `seedingStale`、选秀锁队标志 `draftFinalized` 和当前用户的 `myRoles` / `myPermissions` |
| POST | `/api/tournaments` | 登录 | 创建，创建者自动成为 HOST，初始 `DRAFT`；201 |
| PUT | `/api/tournaments/{id}` | HOST/ADMIN/超管 | 全量配置更新（不修改状态）；已归档返回 409 |
| POST | `/api/tournaments/{id}/status` | HOST/ADMIN/超管 | 生命周期流转 `{status}`；非法边返回 409 |

创建/更新请求体：

```json
{
  "name": "Winter Star Cup",
  "ruleset": "OSU",
  "format": "SOLO_1V1",
  "draftTiming": null,
  "draftMode": null,
  "coachEnabled": false,
  "startDate": "2026-12-20",
  "description": "welcome",
  "registrationOpensAt": null,
  "registrationClosesAt": null,
  "minRank": 1, "maxRank": 100000,
  "minBws": null, "maxBws": null,
  "teamMinSize": null, "teamMaxSize": null,
  "seedingMethod": "Z_SCORE",
  "bracketType": "SINGLE_ELIMINATION",
  "prelimFormat": "NONE",
  "grandFinalResetEnabled": true
}
```

- `name` 1–120；`description` ≤2000；`ruleset` 必填；`format` 缺省 `SOLO_1V1`；`TEAM_PREMADE` 的 `teamMinSize` 缺省 2、`teamMaxSize` 缺省 4，范围 2–16 且下限≤上限。
- `prelimFormat` 缺省 `NONE`；`grandFinalResetEnabled` 缺省 `true`（`SPLIT_DOUBLE_ELIMINATION` 缺省 `false`，关闭后总决赛采用单场决胜）。
- `ruleset`/`format`/`draftTiming`/`draftMode`/`coachEnabled` 仅 `DRAFT` 阶段可改（否则 409 `RULESET_LOCKED` / `FORMAT_LOCKED` / `DRAFT_TIMING_LOCKED` / `DRAFT_MODE_LOCKED` / `COACH_CONFIG_LOCKED`）；对阵已生成后不可改 `bracketType`（409）。
- `coachEnabled` 派生规则：`SOLO_1V1` 强制 `false`；`TEAM_PREMADE` 可选（缺省 `false`）；`TEAM_DRAFT` 随 `draftMode=COACH` 自动设为 `true`，`CAPTAIN` 为 `false`。
- 赛事详情/列表响应同时包含 `draftTiming`、`draftMode` 与 `coachEnabled`；详情在 Summary 基础上增加：`registrationOpensAt`、`registrationClosesAt`、`minRank/maxRank/minBws/maxBws`、`teamMinSize/teamMaxSize`、`seedingMethod`、`bracketType`、`creator:{osuUserId,username,avatarUrl}`、`myRoles:["HOST"|...|"PLAYER"|"SUPER_ADMIN"]`、`myPermissions:["manage","review","mappool","qualifier","bracket","match","staff","view","obs"]`、`updatedAt`。

生命周期合法边：

| 当前 | 可流转至 |
| --- | --- |
| DRAFT | REGISTRATION, ARCHIVED |
| REGISTRATION | QUALIFIERS, ARCHIVED |
| QUALIFIERS | BRACKET, ARCHIVED |
| BRACKET | COMPLETED, ARCHIVED |
| COMPLETED | ARCHIVED |
| ARCHIVED | —（所有写操作 409 `TOURNAMENT_ARCHIVED`） |

对于 `TEAM_DRAFT`，资格赛前选秀须先锁定成队（`FINALIZED`）才能进入 `BRACKET`，否则返回 409 `DRAFT_NOT_FINALIZED`。资格赛后选秀仍可在进入 `BRACKET` 后、生成对阵前锁队。

### 3.3 Staff

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/tournaments/{id}/staff` | 公开（草稿需可见） | `[{id, role, osuUserId, username, createdAt}]` |
| POST | `/api/tournaments/{id}/staff` | HOST/ADMIN/超管；授予 HOST 仅 HOST/超管 | `{osuUserId, username?, role}`；`username` 用于首次录入或替换占位名；201 |
| DELETE | `/api/tournaments/{id}/staff/{staffRoleId}` | 同上；移除 HOST 仅 HOST/超管 | 204；最后一位 HOST 不可移除（409 `LAST_HOST`） |

## 4. 个人赛报名、审核与名单

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/tournaments/{id}/registrations` | 登录 | 提交/重新提交个人报名，201 |
| GET | `/api/tournaments/{id}/registrations/me` | 登录 | `{registration: RegistrationView|null}`，始终 200 |
| POST | `/api/tournaments/{id}/registrations/me/withdraw` | 登录 | 撤回自己的报名/退赛，返回更新后的报名 |
| GET | `/api/tournaments/{id}/registrations?status=&page=&size=` | HOST/ADMIN/超管 | 审核列表，`PageResponse<RegistrationView>` |
| POST | `/api/tournaments/{id}/registrations/{registrationId}/review` | HOST/ADMIN/超管 | `{status, note?}`；审核结果见状态表 |
| GET | `/api/tournaments/{id}/roster` | 公开 | 公示名单（仅 ACTIVE entrant） |

报名请求：

```json
{"rank": 1200, "badgeCount": 1, "note": "晚上有空", "captainVolunteer": false}
```

- 仅 `SOLO_1V1` 或 `TEAM_DRAFT`（`captainVolunteer` 仅 `TEAM_DRAFT` 使用）且赛事状态为 `REGISTRATION`，并需处于报名时间窗口。
- `rank` 缺省取用户档案 `globalRank`；必须 >0。
- `badgeCount` 0–20，缺省 0；BWS 计算：`round2(rank × 100 / (100 + 15 × badgeCount))`，数值越低越强。
- 校验 `minRank ≤ rank ≤ maxRank`、`minBws ≤ bws ≤ maxBws`（配置了才校验），不满足返回 400 `RANK_OUT_OF_RANGE` / `BWS_OUT_OF_RANGE`。
- 同赛事同 osu 用户仅一条记录；`PENDING/APPROVED/WAITLISTED` 重复提交返回 409；`REJECTED/WITHDRAWN` 可重新提交并重置为 `PENDING`。

审核状态合法边：

| 当前 | 可流转至 |
| --- | --- |
| PENDING | APPROVED, WAITLISTED, REJECTED, WITHDRAWN |
| WAITLISTED | APPROVED, REJECTED, WITHDRAWN |
| APPROVED | WITHDRAWN |
| REJECTED / WITHDRAWN | —（选手可重新报名） |

- 审核仅允许赛事处于 `REGISTRATION` 或 `QUALIFIERS`。
- `APPROVED` 时创建/激活 `entrant`（kind=`PLAYER`）；其他结果使已激活 entrant 变为 `WITHDRAWN`。
- `RegistrationView`: `{id, tournamentId, osuUserId, username, rank, badgeCount, bwsScore, status, captainVolunteer, playerNote, reviewNote, reviewedAt, entrantId, createdAt, updatedAt}`。

`GET /api/tournaments/{id}/roster` 响应：

```json
{
  "tournamentId": 1,
  "format": "SOLO_1V1",
  "entrants": [
    {"entrantId": 1, "seed": 1, "kind": "PLAYER", "displayName": "AoiSora", "osuUserId": 2001, "rank": 1200, "bwsScore": 1200.00, "team": null}
  ]
}
```

战队赛的 `entrants[].team` 为 `{id,name,tag,description,coach:CoachInfo|null,members:[{osuUserId,username,rank,bwsScore,role}]}`，其中 `CoachInfo` 为 `{coachRegistrationId,osuUserId,username,rank}`。

## 5. 自由组队（TEAM_PREMADE、ICPC）

创建、编辑、邀请、接受邀请、入队申请及审批、成员变更与提交审核要求总赛事处于 REGISTRATION，且在报名起止时间内（包含两个端点，未配置则该端不限）。工作人员仍可在 REGISTRATION 和 QUALIFIERS 阶段审核。队长退赛沿用阶段限制。赛事详情的 `icpcRosterLocked` 表示已开赛的 ICPC 名单锁定，此时上述报名、退赛和审核均返回 409 `ICPC_ROSTER_LOCKED`。

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/tournaments/{id}/teams?status=&all=false&recruiting=false&page=&size=` | 公开：默认 APPROVED，`recruiting=true` 为招募中的 DRAFT 队伍；`status`/`all` 需审核权限 | `PageResponse<TeamSummary>`；`recruiting` 与 `status`/`all` 同时使用返回 400 |
| POST | `/api/tournaments/{id}/teams` | 登录 | 队长建队 `{name, tag?, description?, rank?, badgeCount?}`；201；初始 DRAFT |
| GET | `/api/tournaments/{id}/teams/mine` | 登录 | 我的队伍、收到的邀请、我的入队申请 |
| GET | `/api/teams/{teamId}` | 公开（APPROVED 与招募中的 DRAFT）；审核中/被拒/已退出的队伍仅成员与 Staff 可见，其他人 404 | 队伍详情 |
| PATCH | `/api/teams/{teamId}` | 队长 | 修改名称/简称/简介（DRAFT/PENDING/WAITLISTED/REJECTED） |
| POST | `/api/teams/{teamId}/submit` | 队长 | 提交审核（DRAFT/REJECTED → PENDING，校验人数上下限） |
| POST | `/api/teams/{teamId}/withdraw` | 队长 | 退赛（REGISTRATION/QUALIFIERS），entrant 置 WITHDRAWN |
| POST | `/api/teams/{teamId}/invite` | 队长 | 邀请 `{osuUserId, username?}`；`username` 用于首次录入或替换占位名；201 成员记录（INVITED） |
| POST | `/api/teams/{teamId}/invitations/{memberId}/accept` | 被邀请人 | 接受邀请并加入（校验上限与是否已在其他队伍） |
| POST | `/api/teams/{teamId}/invitations/{memberId}/decline` | 被邀请人 | 拒绝邀请，204 |
| POST | `/api/teams/{teamId}/leave` | 普通成员 | 离队，204；队长不可直接离队 |
| DELETE | `/api/teams/{teamId}/members/{memberId}` | 队长 | 移除成员，204；不可移除队长 |
| POST | `/api/teams/{teamId}/join-requests` | 登录 | 申请加入 `{tournamentId, message?}`，成功返回 201，赛事不匹配返回 404 |
| POST | `/api/teams/{teamId}/join-requests/{requestId}/cancel` | 申请人本人 | 撤回仍为 PENDING 的申请 → CANCELLED；之后可重新申请 |
| GET | `/api/teams/{teamId}/join-requests` | 队长/成员/审核 Staff | 申请列表 |
| POST | `/api/teams/{teamId}/join-requests/{requestId}/review` | 队长 | `{decision:"APPROVE"\|"REJECT"}`；返回 TeamView |
| POST | `/api/teams/{teamId}/review` | HOST/ADMIN/超管 | `{status, note?}`；通过时校验人数并创建/激活 TEAM entrant |

- 仅 `TEAM_PREMADE` 且赛事处于 `REGISTRATION` 可建队、邀请、接受、申请；审核允许 `REGISTRATION/QUALIFIERS`。
- 队伍名称在赛事内忽略大小写唯一；`name` 1–80、`tag` ≤12、`description` ≤500。
- 队长建队时自动成为 ACTIVE `CAPTAIN`；同一玩家在同一赛事只能属于一支 ACTIVE 队伍。
- 成员变更仅在队伍状态为 `DRAFT/PENDING/WAITLISTED/REJECTED` 时允许；`APPROVED` 后锁定。同意入队/接受邀请时校验 `ACTIVE 成员数 < teamMaxSize`。
- 队伍审核合法边：`PENDING → APPROVED|WAITLISTED|REJECTED|WITHDRAWN`；`WAITLISTED → APPROVED|REJECTED|WITHDRAWN`；`APPROVED → WITHDRAWN`。
- `APPROVED` 时校验 `teamMinSize ≤ ACTIVE 成员数 ≤ teamMaxSize` 并创建/激活 TEAM entrant。
- `TeamView`：`{id, tournamentId, name, tag, description, captainOsuUserId, captainUsername, coach:CoachInfo|null, status, reviewNote, members:[{id, osuUserId, username, rank, bwsScore, memberRole, status, captain}], joinRequests: [...]|null, myRole, myJoinRequestStatus, entrantId, createdAt, updatedAt}`。
- 公开视图不包含 INVITED 成员、joinRequests 与审核备注（`reviewNote` 仅 Staff 与本队成员可见）；`TeamSummary` 为 `{id, tournamentId, name, tag, description, captainName, coach:CoachInfo|null, status, memberCount, createdAt}`。
- `MyTeams`: `{team: TeamView|null, invitations:[{memberId, teamId, tournamentId, teamName, teamTag, inviterName, invitedAt}], joinRequests:[{requestId, teamId, teamName, status, message, createdAt}]}`。

## 5.2 教练通道与战队教练绑定

仅当赛事 `coachEnabled=true` 时开放；同一赛事内教练与选手/队员身份**双向互斥**（若已有 `PENDING/APPROVED/WAITLISTED` 个人报名、ACTIVE 队伍成员、待处理入队邀请或入队申请，报名教练返回 `409 ROLE_CONFLICT`，反之亦然）。教练报名无 Rank/BWS 限制，且不计入 `teamMinSize`/`teamMaxSize`。

### 教练报名通道

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/tournaments/{id}/coaches/registrations` | 登录 | 提交/重新提交教练报名 `{note?}`（≤500）；201 `CoachRegistrationView`；仅 `REGISTRATION` 且窗口内 |
| GET | `/api/tournaments/{id}/coaches/me` | 登录 | `MyCoachView`：`{registration, assignedTeam, incomingInvites, outgoingApplications}` |
| POST | `/api/tournaments/{id}/coaches/me/withdraw` | 登录 | 撤回教练报名（已绑定队伍、已入围选秀或选秀已锁定返回 409 `WITHDRAW_LOCKED`） |
| GET | `/api/tournaments/{id}/coaches?status=&all=false&page=1&size=20` | 公开仅 `APPROVED`；`status`/`all` 需 `review` | `PageResponse<CoachRegistrationView>` |
| POST | `/api/tournaments/{id}/coaches/{coachRegId}/review` | HOST/ADMIN/超管（`review`） | `{status, note?}`；`REGISTRATION/QUALIFIERS`；被绑定/入围选秀时不可撤出 `APPROVED`（409 `COACH_IN_USE`） |
| POST | `/api/tournaments/{id}/coaches/random-assign` | HOST/ADMIN/超管（`manage`） | 可选 `{approvedTeamsOnly?}`；`TEAM_PREMADE` + `coachEnabled`；1 对 1 随机抽签绑定并取消竞争提案，返回 `RandomAssignResult` |

- `CoachRegistrationView`: `{id, tournamentId, osuUserId, username, rank, status, coachNote, reviewNote, reviewedAt, assignedTeamId, assignedTeamName, assignedTeamTag, createdAt, updatedAt}`（公开视图隐藏 `reviewNote`）。
- `RandomAssignResult`: `{assignedCount, unmatchedTeams, unmatchedCoaches, assignments:[{teamId, teamName, coachRegistrationId, coachOsuUserId, coachUsername}]}`。

### 传统战队赛教练匹配与指派（`TEAM_PREMADE` + `coachEnabled`）

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/teams/{teamId}/coach/invite` | 队长 | 邀请已通过且未绑定的教练 `{coachRegistrationId, message?}`；201 `CoachProposalView`（`TEAM_INVITE`） |
| POST | `/api/teams/{teamId}/coach/apply` | 已通过未绑定教练 | 申请执教队伍 `{message?}`；201 `CoachProposalView`（`COACH_APPLY`） |
| GET | `/api/teams/{teamId}/coach/proposals` | 队长 / 绑定教练 / `review` Staff | `CoachProposalView[]` |
| POST | `/api/teams/{teamId}/coach/proposals/{proposalId}/review` | `TEAM_INVITE`：受邀教练；`COACH_APPLY`：队长 | `{decision:"APPROVE"\|"REJECT"}`；`APPROVE` 自动取消同队/同教练其余 `PENDING` 提案 |
| POST | `/api/teams/{teamId}/coach/proposals/{proposalId}/cancel` | 发起人 | 撤回 `PENDING` 提案 → `CANCELLED` |
| PUT | `/api/teams/{teamId}/coach` | HOST/ADMIN/超管（`manage`） | 直接指派教练 `{coachRegistrationId}`；`REGISTRATION/QUALIFIERS`；返回 `CoachInfo` |
| DELETE | `/api/teams/{teamId}/coach` | `manage` Staff（`REGISTRATION/QUALIFIERS`）或队长/绑定教练（`REGISTRATION` 且队伍可编辑） | 解绑教练；204 |

- `CoachProposalView`: `{id, teamId, teamName, teamTag, coachRegistrationId, coachOsuUserId, coachUsername, direction, message, status, createdAt, decidedAt}`。

## 5.5 蛇形选秀战队赛（TEAM_DRAFT）

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/tournaments/{id}/draft` | 公开（非草稿） | 返回 `BoardView`（含可空的 `sessionId`、阶段阻止原因码 `stageReason`、 `draftMode`、`availableCoaches`；匿名隐藏 `playerNote`） |
| PUT | `/api/tournaments/{id}/draft/config` | HOST/ADMIN/超管 | `{rosterSize}`（仅 `SETUP`） |
| POST | `/api/tournaments/{id}/draft/captains` | HOST/ADMIN/超管 | `CAPTAIN` 模式：`{registrationId, ...}`；`COACH` 模式：`{coachRegistrationId, teamName?, teamTag?, teamDescription?}`（仅 `SETUP`），自动创建草稿战队 |
| PUT | `/api/tournaments/{id}/draft/captains/{captainId}/playing-captain` | 对应教练 / HOST / ADMIN | `{osuUserId}`（仅 `COACH` 模式且 `FINALIZED` 前）；切换队内场上队长（首签自动成为场上队长，教练始终不占参赛席位） |
| PATCH | `/api/tournaments/{id}/draft/captains/{captainId}` | 对应队长或教练 / HOST / ADMIN | `{teamName, teamTag?, teamDescription?}`（`FINALIZED` 前可用） |
| DELETE | `/api/tournaments/{id}/draft/captains/{captainId}` | HOST/ADMIN/超管 | 移除队长/教练及其草稿队并重排顺位（仅 `SETUP`） |
| PUT | `/api/tournaments/{id}/draft/order` | HOST/ADMIN/超管 | `{captainIds?}` 或 `{sortBy?}`（仅 `SETUP`；`COACH` 模式禁用 `BWS_*` 与 `QUALIFIER_SEED_*`，返回 400 `INVALID_SORT`） |
| POST | `/api/tournaments/{id}/draft/start` | HOST/ADMIN/超管 | `SETUP → LIVE`（校验 ≥2 队长/教练且候选池人数充足） |
| POST | `/api/tournaments/{id}/draft/picks` | 当轮队长/教练 / HOST / ADMIN | `{registrationId, sessionId, pickNumber, captainId}`，与确认时的盘面不符返回 409 DRAFT_CHANGED。管理员非本轮操作标记 `staffOverride=true` |
| POST | `/api/tournaments/{id}/draft/picks/undo` | HOST/ADMIN/超管 | `{latestPickId}` 必须与当前最后一手一致，过期返回 409 DRAFT_CHANGED。撤销上一手（`LIVE`/`COMPLETED`），状态回到 `LIVE`（`COACH` 模式撤回首签时自动恢复占位或顺延场上队长） |
| POST | `/api/tournaments/{id}/draft/complete` | HOST/ADMIN/超管 | 提前结束（`LIVE → COMPLETED`，校验每队已满足最低人数） |
| POST | `/api/tournaments/{id}/draft/reset` | HOST/ADMIN/超管 | 清空选人并回到 `SETUP`（保留队长/教练名单与队名） |
| POST | `/api/tournaments/{id}/draft/finalize` | HOST/ADMIN/超管 | `COMPLETED → FINALIZED`；锁定成队并创建 `TEAM` entrant（保留教练绑定与场上队长；`AFTER_QUALIFIERS` 自动按参赛成员平均个人种子计算战队种子并退休 `PLAYER` entrant） |

- `BoardView` 新增 `draftMode` 与 `availableCoaches`；`CaptainView` 新增 `coachRegistrationId`、`coachRole`、`playingCaptainOsuUserId`、`playingCaptainUsername`（`COACH` 模式下 `registrationId` 为 null，`totalPicks = 教练数 × rosterSize`）。

## 6. 赛段、图池与 osu! 谱面元数据

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/tournaments/{id}/stages` | 公开 | `StageView[]`（见下） |
| POST | `/api/tournaments/{id}/stages` | HOST/ADMIN/MAPPOOLER | `{name, type, sortOrder?}`；自动创建未发布空图池；201 |
| PATCH | `/api/stages/{stageId}` | 同上 | `{name?, sortOrder?}` |
| DELETE | `/api/stages/{stageId}` | 同上 | 204；被对阵或资格赛场次引用时 409 |
| GET | `/api/stages/{stageId}/mappool` | 公开（仅已发布）；未发布仅 HOST/ADMIN/MAPPOOLER | 未发布且无权限返回 403 `MAPPOOL_UNPUBLISHED` |
| GET | `/api/mappools/{mappoolId}` | HOST/ADMIN/MAPPOOLER | 编辑用，可读取未发布 |
| PATCH | `/api/mappools/{mappoolId}` | HOST/ADMIN/MAPPOOLER | `{name, description}` |
| POST | `/api/mappools/{mappoolId}/publish` / `unpublish` | 同上 | 发布/撤回发布，返回 MappoolView |
| POST | `/api/mappools/{mappoolId}/slots` | 同上 | 新增槽位，201 |
| PUT | `/api/mappool-slots/{slotId}` | 同上 | 全量更新槽位 |
| DELETE | `/api/mappool-slots/{slotId}` | 同上 | 204；被成绩/对局引用时 409 |
| GET | `/api/osu/beatmaps/{beatmapId}` | 登录 | 返回 osu! 谱面元数据（帮助编辑器预填） |

`StageView`: `{id, tournamentId, name, type, sortOrder, mappool:{id,name,published,slotCount,publishedAt,updatedAt}|null}`。
`MappoolView`: `{id, tournamentId, stageId, stageName, stageType, name, description, published, publishedAt, slots:SlotView[], updatedAt}`。
`SlotView`: `{id, mappoolId, category, orderIndex, label, beatmapId, beatmapsetId, artist, title, version, mapper, starRating, mode, totalLength, bpm, customNote, updatedAt}`。

槽位请求体（新增与 PUT 相同）：

```json
{
  "category": "NM", "orderIndex": 1,
  "beatmapId": 1234567, "beatmapsetId": 765432,
  "artist": "Artist", "title": "Title", "version": "Insane", "mapper": "Mapper",
  "starRating": 5.42, "mode": "osu", "totalLength": 125, "bpm": 180.00,
  "customNote": "pool note"
}
```

- `category`：`NM/HD/HR/DT/FM/TB`；`orderIndex` 1–99；`label` 由服务端生成：`NM1`/`HR2`/`TB`；同图池 `(category, orderIndex)` 唯一；TB 每池最多 1 个。
- 若 `artist/title/version` 任一缺失，服务端通过 `OsuApiClient` 按 `beatmapId` 拉取元数据；拉取失败返回 502/503 并提示可手工填写。手填三者齐全时不触发外部请求。
- 谱面元数据也可由 `GET /api/osu/beatmaps/{id}` 预先拉取：

```json
{"id":123,"beatmapsetId":456,"artist":"A","title":"T","version":"Hard","mapper":"M","starRating":5.42,"mode":"osu","totalLength":125,"bpm":180.00,"coverUrl":"https://..."}
```

## 7. 资格赛与 Seeding

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/tournaments/{id}/qualifier-sessions` | 公开（非草稿） | 场次列表 `SessionView[]` |
| POST | `/api/tournaments/{id}/qualifier-sessions` | HOST/ADMIN/REFEREE | `{stageId, name, mpLink?, playedAt?}`；stage 必须为 `QUALIFIERS`；201 |
| PATCH | `/api/qualifier-sessions/{sessionId}` | 同上 | `{name?, mpLink?, playedAt?, status?}`；状态合法边见下 |
| GET | `/api/qualifier-sessions/{sessionId}/detail` | 同上 | 场次 + 当前成绩 + 可用 entrants/slots |
| PUT | `/api/qualifier-sessions/{sessionId}/scores/{entrantId}/{slotId}` | 同上 | `{score, accuracy?, maxCombo?, mods?}`，upsert，200 |
| DELETE | `/api/qualifier-sessions/{sessionId}/scores/{entrantId}/{slotId}` | 同上 | 204 |
| POST | `/api/qualifier-sessions/{sessionId}/import` | 同上 | `{mpLink}`；导入 osu! 多人房间记录 |
| POST | `/api/tournaments/{id}/seeding/generate` | 同上（HOST/ADMIN/REFEREE） | 可选 body `{stageId?, method?}`；需赛事处于 `QUALIFIERS`；写入 entrant.seed |
| GET | `/api/tournaments/{id}/seeding?stageId=&method=` | 公开（非草稿） | 实时计算榜单（不写库），默认使用赛事配置方法 |

`SessionView`: `{id, tournamentId, stageId, stageName, name, mpLink, mpMatchId, status, playedAt, createdByUsername, createdAt, updatedAt, scoreCount}`。
`SessionDetail`: `{session: SessionView, slots: SlotView[], entrants: [{entrantId, displayName, kind, osuUserId}], historicalEntrants: EntrantOption[], scores: ScoreView[]}`。
`historicalEntrants` 返回已有成绩的非活跃参赛者，字段与 `entrants` 相同，仅供查看，不计入当前录分进度。

`ScoreView`: `{id, sessionId, entrantId, entrantName, slotId, slotLabel, score, accuracy, maxCombo, mods, gameIndex, source, updatedAt}`。

- 场次状态：`SCHEDULED → LIVE → COMPLETED`；任意非 `VOID` 可转 `VOID`。
- `mpLink` 支持 `https://osu.ppy.sh/community/matches/{id}`、`https://osu.ppy.sh/mp/{id}` 或纯数字 ID，服务端统一规范化为 `community/matches` 形式；其他域名或格式返回 400 `INVALID_MP_LINK`。导入时按 `beatmap_id` 匹配当前赛段图池槽位，按 `osu_user_id` 匹配 entrant（战队为成员分数求和）；不在图池的局忽略（暖场），同一槽位重复局以最后一局覆盖（`overwritten` 计数）；未匹配玩家计入 `unmatchedOsuUserIds`。
- 未配置 osu! Client 凭据时导入返回 503 `OSU_API_NOT_CONFIGURED`；上游错误 502/503。手工录入始终可用。

`ImportSummary`:

```json
{"sessionId": 1, "mpLink": "https://osu.ppy.sh/community/matches/123", "matchId": 123, "gamesFetched": 15,
 "imported": 12, "overwritten": 2, "ignoredWarmup": 1, "ignoredUnmatched": 0, "unmatchedOsuUserIds": []}
```

### Seeding 计算规则

- 计入槽位：资格赛赛段图池中除 `TB` 外的全部槽位；若无非 TB 槽位则计入全部槽位。无槽位或无可计算成绩时榜单为空。
- 对每个 ACTIVE entrant 取每个槽位在所有非 `VOID` 场次中的最高分；没有成绩的槽位视为 0 参与排名，但完全没有成绩的 entrant 不进入榜单。
- `AVG_RANK`：每个槽位按分数降序做并列排名（1,2,2,4…），取平均排名升序；同分时总分高者优先，其次名称、entrantId。
- `Z_SCORE`：每个槽位以所有参与 entrant（缺失为 0）计算均值与总体标准差 `z=(score-mean)/std`（std=0 时 z=0），取平均 z 降序；同分时总分高者优先，其次名称、entrantId。
- `TOTAL_SCORE`：各槽位最高分求和降序；同分按名称、entrantId。
- `POST generate` 对非空榜单写入 `seed=1..N` 并记录赛段和排名算法。空榜返回 `generated=false`，不会清除过期标记。
- 未发布且无成绩时生成返回空榜。已发布种子过期后，若没有有效成绩，生成返回 409 `SEEDING_EMPTY`。需补录场次并重新发布才能继续。
- 初始状态为 `generated=false, stale=false`。当前赛段和算法的已发布榜单返回 `generated=true, stale=false`。更正计分输入后清除旧种子，返回 `generated=false, stale=true`，重新生成前禁止进入 BRACKET、锁定选秀或生成签表（409 `SEEDING_STALE`）。资格赛后选秀锁队后作废场次返回 409 `DRAFT_FINALIZED`，仍可改名称等展示信息。
- 已有资格赛成绩、比赛记录或选禁引用的槽位禁止换谱、换类别和删除（409 `SLOT_IN_USE`），可修正展示信息。

`SeedingResponse`: `{tournamentId, stageId, method, generated, stale, slots:[{id,label,category,orderIndex}], standings:[{seed, entrantId, displayName, kind, osuUserId, teamId, totalScore, averageRank, averageZ, mapsPlayed, scores:{"12": 123456}}]}`（`scores` 键为 slotId 的字符串形式）。

## 8. 对阵、裁判复核与 OBS

### 8.1 对阵

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/tournaments/{id}/bracket/generate` | HOST/ADMIN/超管 | 可选 body `{bracketType?, force?, bestOf?}`；要求状态 `BRACKET` 且 ≥2 个 ACTIVE entrants；自动创建所需赛段与空图池；返回 BracketResponse |
| GET | `/api/tournaments/{id}/bracket` | 公开（非草稿） | BracketResponse |
| GET | `/api/tournaments/{id}/matches?status=&section=` | 公开（非草稿） | `MatchSummary[]` |
| GET | `/api/matches/{matchId}` | 公开（非草稿） | MatchDetail |

- 生成时取 ACTIVE entrants：有 seed 按 seed 升序，无 seed 按 id 升序，依次分配种子 1..N；对阵规模为不小于 N 的最小 2 的幂（双败至少 4）；轮空（BYE）自动晋级/落位，生成时即可自动完成轮空场次。最大 256。
- `force=true` 仅当淘汰赛没有 LIVE、FORFEIT 或非轮空 COMPLETED 场次时允许重建。
- 单败：种子折叠顺序（如 8 人 `[1,8,4,5,2,7,3,6]`），胜者晋级。
- 双败：胜者组（WB）、败者组（LB）、总决赛（GF）。WB 首轮负者进入 LB 第 1 轮；WB 后续轮负者进入 LB 对应偶数轮；LB 内部胜者按标准路径推进；LB 决赛胜者进入 GF 第二席，WB 冠军进入 GF 第一席。若 GF 第一场由败者组冠军（entrant2）获胜，自动创建 `GRAND_FINAL_RESET` 重置赛；重置赛胜者为冠军。单场 BO 由 `bestOf` 决定（奇数，1–15，默认 5）。
- 自动创建赛段类型映射：按实际轮数使用 `FINALS/SF/QF/RO16/RO32/RO64/RO128/RO256`，双败另建 `GF` 赛段；LB 各轮复用对应 WB 赛段的图池。
- `BracketResponse`:
```json
{
  "tournamentId": 1, "bracketType": "DOUBLE_ELIMINATION",
  "stages": [{"id": 2, "name": "Quarterfinals", "type": "QF", "sortOrder": 1, "mappoolPublished": true}],
  "entrants": [{"entrantId": 1, "displayName": "AoiSora", "seed": 1, "kind": "PLAYER", "osuUserId": 2001, "teamId": null}],
  "rounds": [{"section": "WINNERS", "roundNumber": 1, "roundName": "Winners Round 1", "stageId": 2, "matches": [MatchSummary]}],
  "championEntrantId": null, "totalMatches": 14, "completedMatches": 0
}
```
- `MatchSummary`: `{id, stageId, stageName, section, roundNumber, roundName, matchNumber, bestOf, entrant1: EntrantInfo|null, entrant2: EntrantInfo|null, entrant1Score, entrant2Score, winnerEntrantId, status, scheduledAt, mpLink, slot1Bye, slot2Bye, nextMatchId, nextMatchSlot, loserNextMatchId, loserNextMatchSlot, gamesCount, pendingReviewCount, notes}`。
- `EntrantInfo`: `{entrantId, displayName, seed, kind, osuUserId, teamId}`。
- 冠军判定：存在重置赛时取重置赛胜者；否则 GF 胜者；单败取决赛胜者；未结束则为 null。

### 8.2 单场比赛与状态机

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| PATCH | `/api/matches/{matchId}` | HOST/ADMIN/REFEREE | `{scheduledAt?, bestOf?, mpLink?, notes?}`；终态不可改；bestOf 仅 SCHEDULED 可改（否则 409 `BEST_OF_LOCKED`） |
| POST | `/api/matches/{matchId}/start` | 同上 | `SCHEDULED → LIVE`，要求双方 entrant 均已确定 |
| POST | `/api/matches/{matchId}/import` | 同上 | 仅在 `LIVE` 下导入 mp link，追加/覆盖对局并重新计分 |
| POST | `/api/matches/{matchId}/games` | 同上 | 手工添加一局（仅在 `LIVE`） |
| PATCH | `/api/matches/{matchId}/games/{gameId}/review` | 同上 | 人工复核/裁定某一局 |
| POST | `/api/matches/{matchId}/finalize` | 同上 | `LIVE → COMPLETED`，校验赛点且无待复核局，晋级/落位 |
| POST | `/api/matches/{matchId}/forfeit` | 同上 | `SCHEDULED/LIVE → FORFEIT`，`{winnerEntrantId, reason?}`，晋级/落位 |
| POST | `/api/matches/{matchId}/banpicks` | 同上 | `{phase, entrantId, slotId, actionOrder?}`；201 |
| DELETE | `/api/matches/{matchId}/banpicks/{banpickId}` | 同上 | 204 |

- 合法状态边：`SCHEDULED → LIVE | FORFEIT`；`LIVE → COMPLETED | FORFEIT`；`COMPLETED/FORFEIT` 终态。归档赛事禁止所有写操作。
- `MatchDetail`: `{id, tournamentId, stageId, stageName, section, roundNumber, roundName, matchNumber, bestOf, status, entrant1, entrant2, entrant1Score, entrant2Score, winnerEntrantId, scheduledAt, startedAt, completedAt, mpLink, notes, slot1Bye, slot2Bye, nextMatchId, nextMatchSlot, loserNextMatchId, loserNextMatchSlot, pendingReviewCount, games: GameView[], banPicks: BanPickView[], mappool: {id,name,published,slots:SlotView[]}|null}`。`mappool` 在图池已发布、或请求者有 `match`/`mappool` 权限时返回。
- `GameView`: `{id, gameIndex, slotId, slotLabel, beatmapId, beatmapTitle, mods, entrant1Score, entrant2Score, winnerEntrantId, status, reviewNote, mpGameId}`；`reviewNote` 仅 Staff 返回；未发布图池不返回 `mappool`，此时 `slotLabel` 为 null。
- `BanPickView`: `{id, phase, actionOrder, entrantId, slotId, slot: SlotView|null}`。

三个 MP 导入接口均按事件顺序读取 `events[].game`，按局 ID 去重，跳过进行中的局。若只有进行中的局，返回 409 `MP_GAME_IN_PROGRESS`。若响应缺失事件和兼容的 `games` 列表、分页停滞或超过 100 页，返回 502 `OSU_API_BAD_RESPONSE`，不写入部分结果。

`POST /api/matches/{matchId}/import` 请求 `{mpLink}`，响应 `ImportSummary`：

```json
{"matchId": 7, "mpLink": "https://osu.ppy.sh/community/matches/9001", "mpMatchId": 9001, "gamesFetched": 5,
 "imported": 5, "skippedExisting": 0, "warmup": 1, "replayed": 1, "disconnectReview": 1,
 "unmatchedOsuUserIds": [555], "entrant1Score": 1, "entrant2Score": 1}
```

重复导入同一 mp link 时，已存在的 osu! game id 计入 `skippedExisting`，不会重复写入。

导入分类规则：

1. 若 `beatmap_id` 不属于当前赛段图池，记为 `WARMUP`（忽略）。
2. 按 `osu_user_id` 归属双方 entrant（战队累加 ACTIVE 成员得分）；没有任何匹配玩家的局记为 `WARMUP`。
3. 同一槽位再次出现时，先前 `ACTIVE`/`DISCONNECT_REVIEW` 的局自动改为 `REPLAYED`（重开覆盖），新局生效。
4. 存在 `pass=false` 的参战分数、或一方有分另一方全 0 的局记为 `DISCONNECT_REVIEW`，等待裁判裁定；平分局为 `ACTIVE` 但 `winnerEntrantId=null`，同样需裁定。
5. 系列比分只统计 `status=ACTIVE` 且胜者已确定的局。

人工复核请求：

```json
{"status": "ACTIVE", "entrant1Score": 980000, "entrant2Score": 950000, "winnerEntrantId": null, "reviewNote": "掉线裁定：保留成绩"}
```

- 可修改 `status`、双方分数、`winnerEntrantId`、`reviewNote`（≤500）。
- 将局设为 `ACTIVE` 时：显式 `winnerEntrantId` 优先；否则按分数比较；分数相同且无显式胜者返回 400。
- 非 `ACTIVE` 状态会清空胜者（除非显式指定无效）；`DISCONNECT_REVIEW` 必须在 finalize 前处理。
- 掉线裁定典型用法：保留原分并指定胜者/改分（`ACTIVE`）；或改为 `VOID` 忽略该局；或 `REPLAYED` 标记被重开覆盖。

手工添加一局：

```json
{"slotId": 5, "beatmapId": null, "beatmapTitle": null, "mods": "HD", "entrant1Score": 1000000, "entrant2Score": 900000, "winnerEntrantId": null}
```

- 提供 `slotId` 时使用槽位的 beatmap 信息并校验属于当前赛段图池；否则必须提供 `beatmapId`。
- `status` 缺省 `ACTIVE`；平局需显式 `winnerEntrantId`。

`forfeit` 请求：`{"winnerEntrantId": 1, "reason": "对手未到场"}`；`winnerEntrantId` 必须为参赛双方之一。弃权后仍执行晋级/败者组落位；若为 GF 第一场且 entrant2 获胜，同样触发重置赛。

结算和判弃权时按 `gameIndex` 依次统计有效胜局。到达胜场门槛后仍有有效胜局会返回 409 `EXTRA_ACTIVE_GAME`，须先复核多出的局。弃权理由最多 500 字，另保留“弃权：”前缀。无前置赛的分池双败至少需要 4 个席位，人数不足返回 409 `NOT_ENOUGH_ENTRANTS`。

`finalize`：仅 `LIVE`；待复核局数必须为 0；获胜局数达到 `bestOf/2 + 1` 方可结束（否则 409 `MATCH_NOT_DECIDED`）；结束后写入比分、胜者、`completedAt`，并执行晋级/落位/轮空自动晋级/GF 重置赛逻辑。

### 8.3 OBS 公开视图

`GET /api/obs/tournaments/{id}?matchId=`

- 公开只读；DRAFT 赛事 404。未指定 `matchId` 时按以下顺序选择：`LIVE` → 最早 `SCHEDULED` → 最近 `COMPLETED/FORFEIT`；无对阵时 `match=null`。
- 未选中对阵时，`mappool` 和 `stageName` 取自赛段排序最后的已发布淘汰赛图池；没有符合条件的图池时，两者均为 `null`。
- 仅返回公开字段；未发布图池不返回；不包含 reviewNote 等内部信息。
- 响应：

```json
{
  "tournament": {"id": 1, "name": "Winter Star Cup", "ruleset": "OSU", "format": "SOLO_1V1", "status": "BRACKET"},
  "match": { "...MatchDetail 公共视图（无复核备注；图池未发布时 mappool 为 null）..." },
  "mappool": {"id": 3, "name": "Quarterfinals Mappool", "published": true, "slots": [SlotView]},
  "stageName": "Quarterfinals",
  "generatedAt": "2026-12-23T20:00:00"
}
```

`matchId` 不属于该赛事时返回 404。

## 8.4 前置赛制：小组循环赛（Groups）与瑞士轮（Swiss）

### 小组循环赛（`/api/tournaments/{id}/groups`）

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/tournaments/{id}/groups` | 公开（草稿仅 Staff） | 返回配置、分组积分榜（含 7 条破平原因与 `tied` 标记）、对阵列表与未分组名单 |
| PUT | `/api/tournaments/{id}/groups/config` | HOST/ADMIN/超管 | 更新组数（2–8）、BO、普通/决胜局计分（默认 3/2/1/0）、每组晋级 WB/LB 名额与 `dualMappoolMode`（`NONE\|SLOT_PARITY\|ROUND_SPLIT`）；生成赛程后锁定 |
| POST | `/api/tournaments/{id}/groups/assign` | HOST/ADMIN/超管 | `{mode: "SNAKE_SEED"\|"RANDOM"\|"MANUAL", assignments?}` 执行分组 |
| POST | `/api/tournaments/{id}/groups/generate-matches` | HOST/ADMIN/超管 | 圆桌法生成单循环赛程（同轮跨组递增 `match_number`） |
| PUT | `/api/tournaments/{id}/groups/tiebreak` | HOST/ADMIN/超管 | 人工写入同分仲裁顺序（`tiebreakOrder`） |
| POST | `/api/tournaments/{id}/groups/reset` | HOST/ADMIN/超管 | 清空小组赛对阵并解锁配置 |

### 瑞士轮（`/api/tournaments/{id}/swiss`）

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/tournaments/{id}/swiss` | 公开（草稿仅 Staff） | 返回模式、轮次进度、战绩分桶、6 级排名（含 Buchholz / SB 分）与轮次对阵 |
| PUT | `/api/tournaments/{id}/swiss/config` | HOST/ADMIN/超管 | 更新 `mode`（`WIN_LOSS_BUCKET\|FIXED_ROUNDS`）、`totalRounds`、`winsToAdvance`、`lossesToEliminate`、`bestOf`、`advanceWbCount`、`advanceLbCount`、`pool1UntilRound` |
| POST | `/api/tournaments/{id}/swiss/start` | HOST/ADMIN/超管 | 锁定配置并生成第 1 轮配对 |
| POST | `/api/tournaments/{id}/swiss/next-round` | HOST/ADMIN/超管 | 当前轮全部完赛后，使用一般图最大匹配生成下一轮配对，优先避免重赛 |
| PUT | `/api/tournaments/{id}/swiss/tiebreak` | HOST/ADMIN/超管 | 人工写入同分仲裁顺序（`tiebreakOrder`） |
| POST | `/api/tournaments/{id}/swiss/reset` | HOST/ADMIN/超管 | 清空瑞士轮对阵并解锁配置 |

瑞士轮支持 4–256 个参赛席位，超限时 `start` 或 `next-round` 返回 409 `TOO_MANY_ENTRANTS`。首轮按种子安排，后续在整轮内依次最小化重赛场数、胜差超过 1 的场数、跨战绩场数和总胜差。若配对期间输入变化，服务会重新校验并拒绝写入过期方案（409 `SWISS_PAIRING_CHANGED` 或对应的阶段、名单、轮次错误）。刷新后按最新状态操作。

小组赛和瑞士轮的榜单提供 `bracketExists` 和 `canReset`，并列行通过 `tieGroup` 标识同分组。破平请求体为 `{items: [{entrantId, tiebreakOrder}]}`，顺位从 1 开始。瑞士轮另有 `eligibleCount`，每场比赛带 `rematch` 标志。

同一未决同分组跨越晋级区时 `readyForBracket=false`，生成签表返回 409 `UNRESOLVED_QUALIFICATION_TIE`。同区并列不阻止晋级。签表生成后修改顺位返回 409 `BRACKET_EXISTS`。

分组必须覆盖全部合资格参赛者，组数须与配置相同，每组至少两人或两队。生成小组赛程、瑞士轮下一轮或淘汰赛对阵前会复核名单。若存在退赛或其他名单变化，返回 409 `PRELIM_ROSTER_CHANGED`，保留已打场次，不自动递补。

小组赛或瑞士轮全部完赛后，`POST /api/tournaments/{id}/bracket/generate` 自动调用对应 `extractQualifiers` 提取胜/败者组名单注入淘汰赛（如 `SPLIT_DOUBLE_ELIMINATION`）；强制重建淘汰赛（`force=true`）仅删除淘汰赛区块，保留全部前置赛段对阵。

## 8.5 吃鸡缩圈赛（Battle Royale）

筹备时退赛或撤销资格会一并移除手动或自动分配的席位及其未使用的自选图。启动时复核全房有效资格和签到人数。遗留失效席位需先移除或重新分房（409 `ROOM_ROSTER_STALE`）。开赛后禁止变更签到（409 `CHECK_IN_LOCKED`）及撤销参赛资格。

基础路径：`/api/tournaments/{id}/battle-royale`

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `` | 公开（草稿仅 Staff） | 赛事级配置、房间摘要、未分房选手、完整 2–15 缩圈对照表与当前用户的 `myRoomId` |
| PUT | `/config` | HOST/ADMIN/超管 | 更新 `scoringFormula`（`MP5_2025\|MP5_2026`）、`flowPreset`（`CLASSIC_2025\|SUMMER_2026`）、倍率、规则阈值与抽奖最低轮次 |
| POST | `/rooms` | HOST/ADMIN/超管 | 创建房间（代码、名称、PP 分档、开赛时间、公开/锁定开关） |
| POST | `/rooms/auto-assign` | HOST/ADMIN/超管 | 按 PP 降序分房，空值排在最后 |
| GET | `/rooms/{roomId}` | 公开（严格遮蔽未揭示暗选图） | 房间详情：缩圈流程、存活与积分榜（含 Z 分和与抽奖权重）、可见图池与逐局明细 |
| PATCH / DELETE | `/rooms/{roomId}` | HOST/ADMIN/超管 | 更新房间，删除仅限 `SETUP` |
| POST / PATCH / DELETE | `/rooms/{roomId}/players[/{entrantId}]` | HOST/ADMIN/超管 | 增删选手、签到切换、人工破平序 `manualTiebreakOrder` |
| PUT | `/rooms/{roomId}/self-pick` | 本房选手 | `SETUP` 且未锁定时提交/修改本人暗选图（返回非阻塞规则提示 `ruleWarnings`） |
| POST / PATCH / DELETE | `/rooms/{roomId}/maps[/{mapId}]` | HOST/ADMIN/超管 | 管理房主固定图（含压轴 `isFinale`）与选手暗选图审核 |
| POST | `/rooms/{roomId}/start` | HOST/ADMIN/REFEREE | 锁定暗选图、公开固定图、按签到人数锁定 2–15 缩圈表并进入 `LIVE` |
| POST | `/rooms/{roomId}/draw` | HOST/ADMIN/REFEREE | 按“每轮必含固定图 + 压轴图锁定最终局”规则随机抽图（支持 `explicitMapId`） |
| PUT | `/rooms/{roomId}/games/{gameId}/scores` | HOST/ADMIN/REFEREE | 批量录入 Score v2 成绩，自动执行固定/奖励 Mod 与 EZ 累乘倍率、排名平均分与 Z 分计算 |
| POST | `/rooms/{roomId}/games/{gameId}/import` | HOST/ADMIN/REFEREE | 从 mp link 拉取指定局成绩并自动计分 |
| POST | `/rooms/{roomId}/advance-round` | HOST/ADMIN/REFEREE | 淘汰末位选手并推进轮次；决赛轮结束后加冕冠军并计算抽奖权重 |
| POST | `/rooms/{roomId}/reset` | HOST/ADMIN/超管 | 清空对局记录与淘汰状态，回到 `SETUP` |

- 房间摘要的 `fixedMapsPublished` 是实际发布标志，`canViewFixedMaps` 表示当前用户可看完整固定图池。开赛时自动发布固定图。取消发布后，已抽取的谱面仍公开。重置保留发布开关并清除抽取记录和揭示标记。
- 录分与纠错限 LIVE 房间当前轮的非 VOID 对局。提交 `{voidGame: true}` 删除本局成绩并作废，随后可补抽。
- `roomCount` 介于人数除以单房上限向上取整与人数除以二向下取整之间，单房上限默认 12，可选 2–15。无解时保留现有分配。移除或调房会撤回原房未用的自选图，未移房者保留。锁图后须先解锁。
- `standings[]` 包含 `ppSnapshot`、`ppSource`、`ppRuleset`、`ppCapturedAt`。OSU 使用用户资料的 PP（`OSU_PROFILE`），其他模式或资料缺失时留空。历史值标为 `LEGACY`，不参与排序。开赛前可手动填写 `ppSnapshot`（`MANUAL`）。
- 存在 LIVE 或 COMPLETED 房间时修改全局配置返回 409 `BR_CONFIG_LOCKED`。已抽出或完赛的赛图禁止修改和删除（`MAP_LOCKED`）。显式指定和自动抽图沿用相同的审核、去重、后续轮固定图及压轴图限制。缺图时返回 `MISSING_FIXED_MAP`、`MISSING_FINALE` 或 `NO_MAPS_AVAILABLE`。

手动录分、导入和作废仅适用于 `LIVE` 房间的当前轮。每局必须按抽图名单为每人提交一条成绩，缺席者可提交零分并设置 `disconnected=true`。MP 导入会为缺失者补断线行。作废局保留记录且不可恢复，补赛使用空出的轮内局号。结算时有效局号必须恰好覆盖 1 至本轮规定局数，每局均须完成。

## 8.6 ICPC 团队图池马拉松（ICPC）

基础路径：`/api/tournaments/{id}/icpc`

- 允许在报名阶段提前开赛。开赛时在赛事锁内校验每队实际人数、保存队伍 ID 与名称并锁定名单，直到重置。每次开赛递增 `runNumber`。最小队伍人数为 1 时默认只需 1 人过图。
- 比赛窗口与提交时间按整秒保存，舍去小数秒。配置时间字段省略表示保留，SETUP 时显式 null 表示清空。未指定起点时开赛取当前时间，未指定终点时取起点加 `durationMinutes`。显式起止窗口优先，实际窗口须为 10–1440 分钟，封榜时长不能超过实际窗口。
- 自封榜时刻起，所有状态的公开记录均 `masked=true`，`score`、`accuracy`、`maxCombo` 为空，隐藏备注及 Mods。有效提交的 `outcome` 为 FROZEN，其余记录保留违规、作废或窗口外状态且不计分。赛后保持遮蔽直到解封。
- 谱面查询返回 `status`。客户端只应用与当前 ID 一致的查询结果，映射为 `mapStatus`，可在同一 ID 下手工修订。更换 ID 后必须为新谱面重新填写或查询元数据。
- MP 同步按房间独立提交，每次提交复查权限、赛事、比赛轮次与绑定。单房可提交 `expectedMatchId` 和 `expectedRunNumber`，换绑或重开会拒绝过期写入。无可用结束或开始时间及未来时间的局不导入，单列 `skippedUnverifiedTime`，需人工核对。控制台按房间显示进度，超时后停止，刷新 `rooms` 的 `lastImportedAt`、`lastImportNote` 和流水核对。重试按队伍、局及选手去重。

- 规则默认值：13 张图（A–M）、180 分钟窗口（如 20:00–23:00）、TS3（允许配置为 TS1 1–16 人）、每队一个 MP 房且同时最多 `maxSimultaneousPlayers=1` 人上机、单图 `≥500,000` 过图、`solversRequired=2` 名不同队员过图即 AC、`<400,000` 失败尝试 `+15` 分钟罚时、`[400,000, 500,000)` 为免罚时安全区、罚时仅对已 AC 题目生效、最后 `freezeMinutesBeforeEnd=60` 分钟封榜。
- 排名顺序：`solvedCount DESC` → `totalPenaltyMinutes ASC` → `lastSolveMinute ASC` → `entrantId ASC`；每题最早可见 AC 标记 `FIRST_BLOOD`。
- 公开访问：`problemsPublished=false` 时非 Staff 看不到题面与提交；封榜期间非 Staff（或未传 `includeFrozen=true` 的 Staff）看到的封榜后有效尝试被遮蔽为 `FROZEN`（分数、准确率、Combo 置空），对应格状态为 `FROZEN_PENDING`。

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `` | 公开（`includeFrozen=true` 仅 Staff） | 完整 ICPC 看板：配置、题目统计与一血、队伍矩阵榜单、MP 房绑定与近期尝试 |
| PUT | `/config` | HOST/ADMIN/超管 | 更新赛制参数；`SETUP` 后锁定计分与时间窗口（`ICPC_CONFIG_LOCKED`），封榜生效或结束后锁定封榜时长 |
| POST | `/problems` | MAPPOOLER/HOST/ADMIN | 新增题目（缺曲名/曲师时在事务外拉取 osu! Beatmap 元数据） |
| POST | `/problems/batch` | MAPPOOLER/HOST/ADMIN | 批量新增题目（最多 26 张 A–Z） |
| PATCH / DELETE | `/problems/{problemId}` | MAPPOOLER/HOST/ADMIN | 更新/删除题目；开赛或已有尝试后仅允许改气球色与备注（`PROBLEM_LOCKED`） |
| POST | `/start` | HOST/ADMIN/超管 | `SETUP → LIVE`，自动发布题面、补齐时间窗口与队伍房间 |
| POST | `/finish` | HOST/ADMIN/超管 | `LIVE → COMPLETED`，可选 `{unfreeze: true}` 同步解封 |
| POST | `/unfreeze` | HOST/ADMIN/超管 | 一键解封榜单（`LIVE` 或 `COMPLETED`） |
| GET | `/console` | 评审、管理或图池权限 | 一次计分返回 `{board, attempts}`，默认公开预览，`includeFrozen=true` 查看评审数据 |
| GET | `/reset-preview` | HOST/ADMIN/超管 | 返回 `{tournamentId, count, revision}`，计数包含全部待删除记录，与筛选和参赛状态无关 |
| POST | `/reset` | HOST/ADMIN/超管 | 必须原样提交确认时的预览对象，版本或数量不符返回 409 `ICPC_RESET_STALE`。清空记录、解除名单锁并回到 `SETUP`（保留配置、题面与房间绑定） |
| PUT | `/rooms/{entrantId}` | 裁判/管理 或 本队队长 | 绑定/解绑队伍 MP 房间（赛事内唯一，`MP_LINK_IN_USE`） |
| POST | `/rooms/{entrantId}/import` | HOST/ADMIN/REFEREE | 事务外拉取 MP 事件流，按 `end_time`/`start_time` 分类导入 `VALID` / `VIOLATION_MULTI_PLAYER` / `OUT_OF_WINDOW`，幂等去重 |
| POST | `/rooms/import-all` | HOST/ADMIN/REFEREE | 批量导入所有已绑定队伍 MP 房，返回单房结果汇总 |
| GET | `/attempts` | 公开（按发布与封榜规则遮蔽） | 查询尝试流水（支持 `entrantId`、`problemId`、`status`、`includeFrozen`） |
| POST | `/attempts` | HOST/ADMIN/REFEREE | 人工补录校验成员和比赛窗口。`score` 必填且非负，允许 0，`accuracy` 取 0–100，`maxCombo` 为非负整数，禁止未来时间 |
| POST | `/attempts/{attemptId}/void` | HOST/ADMIN/REFEREE | 作废尝试记录（终态，不可恢复） |

## 9. RBAC 权限矩阵

| 能力 | 公开 | PLAYER | MAPPOOLER | REFEREE | STREAMER / COMMENTATOR | HOST / ADMIN | 超管 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 浏览公开赛事/已发布图池/名单/对阵/榜单/OBS | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| 查看未发布图池（GET mappool / mappools） | ❌ | ❌ | ✅ | ❌ | ❌ | ✅ | ✅ |
| 赛段/图池/槽位管理、发布、谱面拉取辅助 | ❌ | ❌ | ✅ | ❌ | ❌ | ✅ | ✅ |
| 个人报名/退赛、建队/邀请/申请 | ❌ | ✅（登录用户） | — | — | — | — | — |
| 审核报名与队伍 | ❌ | ❌ | ❌ | ❌ | ❌ | ✅ | ✅ |
| 资格赛场次/成绩/mp 导入/生成种子 | ❌ | ❌ | ❌ | ✅ | ❌ | ✅ | ✅ |
| 生成/重建对阵 | ❌ | ❌ | ❌ | ❌ | ❌ | ✅ | ✅ |
| 比赛开始/导入/复核/结束/弃权/B-P | ❌ | ❌ | ❌ | ✅ | ❌ | ✅ | ✅ |
| 生命周期流转、编辑赛事 | ❌ | ❌ | ❌ | ❌ | ❌ | ✅ | ✅ |
| Staff 角色管理 | ❌ | ❌ | ❌ | ❌ | ❌ | ✅ | ✅ |
| 授予/移除 HOST | ❌ | ❌ | ❌ | ❌ | ❌ | 仅 HOST | ✅ |

- `HOST/ADMIN` 拥有该赛事全部权限；仅 `HOST` 或超管可授予/移除 `HOST`，且最后一位 HOST 不可移除。
- 超管由 `OSU_ADMIN_IDS` / `OSU_STAFF_IDS` 配置，拥有全部赛事的全部权限；创建赛事时创建者自动成为 HOST。
- `PLAYER` 为派生角色：存在 APPROVED 个人报名或属于任一 APPROVED/ACTIVE 队伍成员；不存储在 Staff 表中。
- 前端依据 `myPermissions` 隐藏按钮仅用于交互；后端接口始终独立鉴权。

## 10. 健康检查

`GET /api/health` → `{"status":"ok"}`，公开。
