# osu! 赛事管理最小版

用户要求清空旧项目，以 Spring 从零重建，并选择「先最小」。以下功能范围和技术细节由实现者确定，作为第一版起点。

## 目标与范围

本机管理员可以创建赛事、查看赛事列表与详情、按 osu! 用户 ID 手动录入和移除选手。数据重启后保留；不同赛事的名单隔离，同赛事不允许重复 osu! ID。

第一版不实现 osu! OAuth/API、赛程、图池、成绩、队伍、公开报名或多用户权限。手工输入的账号信息不代表经过 osu! 校验。

## 方案

- 采用 Spring Boot 单体 + 原生 HTML/CSS/JS：单进程启动，足够支持当前最小交互。
- Spring Boot + Vue/React：适合未来复杂界面，但当前不引入前端构建和独立开发服务器。
- Node.js + NestJS：同样可行；用户已经指定 Spring，不更换后端生态。

## 实现者决定

Java 17 作为编译基线，Spring Boot 3.5.16，Maven，Spring JDBC，H2 文件数据库。页面放在 resources/static，与 API 同源。默认只监听 127.0.0.1:8080；此版无账号权限，只作为本地管理工具。

赛事字段：名称（去除首尾空白，1–120 字符）、模式（OSU/TAIKO/CATCH/MANIA）、开始日期（可空，不含时区）、简介（最多 2000 字符）。返回 ID 和实时选手数。

选手字段：osu! ID（1–2147483647）、用户名（去除首尾空白，1–32 字符）。允许同一个选手参加不同赛事，禁止同赛事重复 ID。不存在的赛事/选手返回 404，非法输入返回 400，重复录入返回 409。错误响应包含 message。

GET/POST /api/tournaments；GET /api/tournaments/{id}；GET/POST /api/tournaments/{id}/participants；DELETE /api/tournaments/{id}/participants/{participantId}。

## 清理与验收

旧项目所有顶层文件已移入 .local-backups/before-rebuild-20261113，包含 .env 和旧 SQLite 数据；不迁移旧业务。备份、数据、构建缓存均忽略，不进入源码。

验收：真实数据库集成测试覆盖业务规则；打包为可运行 JAR；启动后验证页面/API，验证文件数据重启后仍存在。README 给出启动、测试、数据位置与已知边界。
