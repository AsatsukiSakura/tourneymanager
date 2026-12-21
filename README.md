# Tourney Manager

从零搭建的 Spring Boot osu! 赛事管理最小版。一个 Java 进程提供页面和 API，不需要 Node.js、npm、独立数据库或 osu! API 密钥。

## 当前功能

- 创建赛事：名称、四种游戏模式、可选开始日期和简介。
- 查看赛事列表、详情和选手数量。
- 按 osu! 用户 ID 手动添加、移除选手；同赛事禁止重复 ID。
- H2 文件数据库保存数据，重启后保留。
- 中文管理页面，支持窄屏；表单校验、空状态和错误提示。

此版本供本机单人管理，默认监听 `127.0.0.1`，没有登录或权限系统。手工录入的 osu! ID 和名称未经官方验证。尚未包含 OAuth、公开报名、队伍、图池、赛程与成绩同步。

## 启动

需要 **JDK 17 或以上**（建议 JDK 21），设置 `JAVA_HOME` 指向 JDK 安装目录。项目自带 Maven Wrapper，首次构建需联网下载 Maven 和依赖。

Windows PowerShell，在项目根目录运行：

```powershell
.\mvnw.cmd spring-boot:run
```

macOS / Linux：

```sh
sh ./mvnw spring-boot:run
```

浏览器打开 <http://127.0.0.1:8080>。在终端按 Ctrl+C 停止。

也可以在 IntelliJ IDEA 中打开 `pom.xml`，选择 JDK，运行 `TourneyManagerApplication`。

## 测试与打包

```powershell
.\mvnw.cmd verify
java -jar .\target\tourney-manager-0.1.0.jar
```

测试使用独立的内存数据库，不改动本地赛事数据。覆盖赛事创建/读取、字段边界、四种模式、重复选手、赛事间名单隔离和移除。

## 配置和数据

默认数据库文件：项目根目录下的 `data/tourneymanager.mv.db`。始终从同一个工作目录启动，避免相对路径指向不同数据库。备份数据库前先停止服务。

可选环境变量：

| 变量 | 默认值 | 用途 |
| --- | --- | --- |
| `PORT` | `8080` | HTTP 端口 |
| `DB_URL` | `jdbc:h2:file:./data/tourneymanager;DB_CLOSE_ON_EXIT=FALSE` | H2 数据文件位置 |

例如在 PowerShell 中运行 `$env:PORT = '8081'` 后启动，即使用 8081 端口。

数据库结构在 `src/main/resources/schema.sql`，启动时创建不存在的表，不清空已有数据，并设置 `WRITE_DELAY 0` 让提交即时写入。后续修改结构时应引入版本化迁移。

## 项目结构

```text
src/main/java/com/tourneymanager/
  TourneyManagerApplication.java
  tournament/        # 赛事/选手模型、控制器、服务和 JDBC 数据访问
  common/            # API 错误处理
src/main/resources/
  application.yml
  schema.sql
  static/            # HTML、CSS 和 JavaScript 管理页面
src/test/java/       # MockMvc + H2 集成测试
docs/superpowers/    # 本次重建的范围、计划与验证记录
```

## API

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| GET | `/api/tournaments` | 赛事列表，按创建顺序倒序 |
| POST | `/api/tournaments` | 创建赛事 |
| GET | `/api/tournaments/{id}` | 赛事详情 |
| GET | `/api/tournaments/{id}/participants` | 参赛名单 |
| POST | `/api/tournaments/{id}/participants` | 添加选手 |
| DELETE | `/api/tournaments/{id}/participants/{participantId}` | 移除选手 |

POST 使用 `Content-Type: application/json`。创建赛事示例：

```json
{"name":"Winter Cup","ruleset":"OSU","startDate":"2026-12-01","description":"个人赛"}
```

模式可选 `OSU`、`TAIKO`、`CATCH`、`MANIA`；日期和简介可省略。添加选手示例：

```json
{"osuUserId":124493,"username":"Player One"}
```

创建返回 201，删除成功返回 204，输入错误返回 400，资源不存在返回 404，重复 ID 返回 409。业务错误使用 `{"message":"说明"}`。

## 旧项目备份

本次重建前的源码、构建产物、配置、`.env` 和旧 SQLite 数据完整保存在 `.local-backups/before-rebuild-20261113/`。新项目不读取这份备份，也不自动迁移旧数据。

`.local-backups/` 可能包含密钥，已加入 `.gitignore`；请不要上传或共享。`data/`、`target/` 和本地构建缓存 `.tools/` 同样不进入版本控制。
