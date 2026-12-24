# 校园直聘 · Student Employment

面向高校的校园招聘与就业管理平台。学生从查看岗位、投递简历到确认录用，企业从筛选候选人到发出录用通知，双方可以在同一个系统里跟进每一步。指导老师按专业查看就业证明，管理员负责企业审核和平台运营。

[快速启动](#快速启动) · [本地开发](#本地开发) · [部署与迁移](university-student-employment-backend/engineering/ENGINEERING-DELIVERY.md) · [贡献指南](CONTRIBUTING.md) · [AGPL-3.0-only](LICENSE)

![校园直聘桌面端首页](docs/portal.jpg)

<details>
<summary>查看登录页</summary>

![校园直聘登录页](docs/login.jpg)

</details>

截图来自前端构建版本，使用模拟接口展示空数据状态。

## 四种工作台

| 角色 | 主要操作 |
| --- | --- |
| 学生 | 编辑简历、匹配职位、投递、沟通、参加面试、查看录用通知 |
| 企业 | 维护企业资料、发布岗位、筛选简历、邀约面试、发送录用通知 |
| 指导老师 | 按授权专业查看、确认和导出就业证明 |
| 管理员 | 审核企业、管理账号和公告、查看招聘统计 |

[前端](employment-front/)用 Vue 3、TypeScript、Vite、Pinia 和 ECharts 构建，桌面端使用 Element Plus，移动端使用 Vant。[后端](university-student-employment-backend/)使用 Java 21、Spring Boot、Spring Security、MyBatis-Plus 和 MySQL 8。WebSocket 用于实时通信，AI 助手通过 SSE 流式返回结果。

## 快速启动

**想体验预置账号，请跳到[本地开发](#本地开发)。** 下方的 Docker Compose 方案从空库开始，默认只允许本机访问，短信功能关闭。AI 密钥可以留空。

准备 Docker Compose v2 和 Node.js 22。在项目根目录执行以下命令。第一条命令只需运行一次，它会生成四个独立的随机值，保存在本机，不会覆盖已有配置。也可按[容器说明](university-student-employment-backend/engineering/ENGINEERING-DELIVERY.md)手动填写模板。

```bash
node docs/init-compose.mjs
cd university-student-employment-backend/engineering/containers
docker compose --env-file compose.env.local build backend frontend
docker compose --env-file compose.env.local up -d
docker compose --env-file compose.env.local ps -a
```

迁移服务 `migrate` 以退出码 0 结束属于正常情况。后端健康检查通过后，打开 [http://127.0.0.1:8088](http://127.0.0.1:8088)。检查岗位接口时，新库应返回空列表。

```bash
curl -fsS 'http://127.0.0.1:8088/api/v1/jobs?pageSize=1'
```

在同一目录执行 `docker compose --env-file compose.env.local down` 可停机并保留数据卷。请备份配置、数据库和上传附件，已有数据卷时请勿直接重新生成数据库密码。

## 本地开发

准备 JDK 21、Maven 3.9、MySQL 8 和 Node.js 22。下列命令使用 Bash，两个终端均从项目根目录开始。

### 1. 配置独立的开发库

创建空库 `employment_dev` 和仅对该库有建表及读写权限的同名用户。开发模式启动时自动执行 `schema.sql` 和 `data.sql`，请勿连接真实业务库。

```bash
cd university-student-employment-backend
cp -n employment-server/.env.example employment-server/.env.local
openssl rand -hex 32
```

编辑 `employment-server/.env.local`。把数据库密码填入 `DB_PASSWORD`，把刚生成的随机值填入 `EMPLOYMENT_JWT_SECRET`。按需调整数据库地址和用户名。检查终端中是否已有同名环境变量，以免覆盖本地配置。

### 2. 在第一个终端启动后端

```bash
mvn -DskipTests package
java -jar employment-server/target/employment-server-0.1.0-SNAPSHOT.jar --spring.profiles.active=dev
```

### 3. 在第二个终端启动前端

```bash
cd employment-front
npm ci
npm run dev
```

打开 [桌面首页](http://127.0.0.1:5173/) 或 [移动首页](http://127.0.0.1:5173/m/home?mobile=1)。Vite 将 API 请求代理到本机 8080 端口。

仅在隔离开发环境中使用预置账号。学生为 `student1`，企业为 `company1`、`company2`，管理员为 `admin`，初始密码均为 `123456`。可以先用学生账号完善简历，再用企业账号体验招聘流程。

> **数据安全**　正常启动无需执行 `npm run seed`。该脚本使用独立的数据库配置，会删除并重建业务数据。任何情况下都不要将演示库、默认密码或开发接口暴露到公网。

## 验证与部署

- 在 `employment-front` 运行 `npm run build` 和 `npm run build:demo`，分别检查正式版和短信演示版。只部署正式版。
- 在 `university-student-employment-backend` 运行 `mvn verify`。要执行数据库集成测试，准备专用、可销毁的 MySQL 实例，参照[验证工作流](.github/workflows/verification.yml)设置测试环境变量并运行 `mvn -DmysqlTests=true verify`。
- 生产环境通过独立的 Flyway 迁移进程管理表结构。升级前先备份，在副本上验证迁移和恢复流程。上线前请阅读[安全说明](SECURITY.md)。

## 开源与署名

Copyright © 2026 [lyyydef](https://github.com/lyyydef) · [项目源码](https://github.com/lyyydef/student-employment)

本项目采用 [GNU Affero General Public License v3.0 only](LICENSE)。允许商业使用。修改本程序并让用户通过网络与修改版交互时，请在界面显著位置向这些用户免费提供获取该版本对应源码的途径。项目在帮助中心的「关于校园直聘」中提供源码入口，部署修改版时请更新为实际运行版本的源码地址。

请尊重原作者和贡献者的工作。用于课程、论文或比赛时，请注明引用来源与自己完成的部分。详见[版权与引用说明](NOTICE.md)。
