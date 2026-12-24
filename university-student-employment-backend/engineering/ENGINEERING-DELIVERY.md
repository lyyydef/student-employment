# 持续集成与数据库版本迁移

## GitHub Actions

工作流在推送、拉取请求和手动触发时运行。第一项任务使用 Java 21、Node 22 和独立 MySQL 跑前端生产版及短信演示版构建、后端回归和数据库迁移测试，并归档测试结果。第二项任务构建容器，验证空库迁移、应用读库、页面深链接和生产版的短信开关。

## Docker Compose

进入本目录下的 `containers`，复制 `compose.env.example` 为 `compose.env.local`。分别为数据库管理员、迁移账号、应用账号、JWT 生成独立随机密码，例如 `openssl rand -hex 24`。使用的 MySQL 数据库为 `employment_platform`。

```bash
docker compose --env-file compose.env.local build backend frontend
docker compose --env-file compose.env.local up -d
docker compose --env-file compose.env.local ps -a
curl -fsS 'http://127.0.0.1:8088/api/v1/jobs?pageSize=1'
```

默认只有本机可访问前端的 8088。前端代理 API 和 WebSocket。数据库端口和应用端口留在容器网络内。启动顺序是数据库就绪、迁移完成、后端健康、前端启动。新容器环境以空数据库开始，样例数据和线上备份按各自的导入流程处理。

数据库与上传附件使用独立命名卷。日常停止使用 `docker compose --env-file compose.env.local down` 保留数据卷。在阿里云现有部署继续通过 systemd 运行时，只需使用下方独立迁移命令；Compose 是独立部署方案。

## Flyway 版本

| 版本 | 内容 |
|---|---|
| V1 | 早期发布版的业务表基线 |
| V2 | 新增校招活动参与表，记录提醒和签到 |
| V3 | 账号凭据 |
| V4 | 管理员密码申请与面试反馈 |
| V5 | 求职探索与职位条件 |
| V6 | 招聘沟通 |
| V7 | 录用通知书、指导老师范围与就业证明 |

版本脚本位于 `employment-server/src/main/resources/db/migration`。发布后的 V 文件保持原样，新变更加下一版本。开发环境的 `schema.sql` 继续支持本机直接启动，同步维护最新表结构。正常应用进程的 Flyway 自动初始化关闭，迁移由单独命令执行，使用独立的数据库用户。

从有 Java 21 的操作环境执行下列命令。先按目标环境设置 `MIGRATION_DB_URL`、`MIGRATION_DB_USER` 和 `MIGRATION_DB_PASSWORD`。迁移账号仅授予目标库的变更权限，业务进程仍使用业务账号。

```bash
java -Dloader.main=com.employment.migration.DatabaseMigration \
  -cp /path/to/app.jar org.springframework.boot.loader.launch.PropertiesLauncher migrate
java -Dloader.main=com.employment.migration.DatabaseMigration \
  -cp /path/to/app.jar org.springframework.boot.loader.launch.PropertiesLauncher validate
```

首次接管已有的 19 表发布库时，备份数据库和附件，在恢复出来的副本上先验证。核对目标库后，用相同启动方式执行 `baseline-v1`，再执行 `migrate` 和 `validate`。基线命令检查 V1 已发布表的列和主要业务唯一约束。少了旧约束或表结构更早的库，应先按部署文档完成旧版 SQL 迁移。

```bash
java -Dloader.main=com.employment.migration.DatabaseMigration \
  -cp /path/to/app.jar org.springframework.boot.loader.launch.PropertiesLauncher baseline-v1
```

升级前后记录应用版本、数据库版本和行数。保留备份，失败时根据现有部署文档将数据库和附件恢复至独立位置再切换。
