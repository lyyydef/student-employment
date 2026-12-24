# 部署与运维手册

> 本文保留阶段开发记录。当前支持学生、企业、指导老师和管理员。安装与发布请先查阅[项目首页](../../README.md)，数据库变更以版本迁移脚本为准。

[回工程总册](README.md) · [功能与技术设计](DESIGN.md) · [测试与放行](QUALITY.md)

## 1. 发布路径与当前进度

建议首发采用 Linux 单机上的 Nginx、Java 21 和 MySQL 8.0。先开一个只用合成数据的试运行地址，再决定是否接受真实用户及真实资料。需准备主机、域名及证书、具备部署权限的操作员、数据库管理员、备份位置和发布窗口。首发由一个 Spring Boot 实例处理请求与后台任务。

| 里程碑 | 退出条件 | 当前状态 |
| --- | --- | --- |
| M0 固定发布候选 | 产物构建通过，版本、产物校验值及数据库脚本已登记 | JAR 和前端 dist 已构建，工作区基线待固定为发布版本 |
| M1 独立生产配置演练 | 空库、生产配置、公开职位和三角色身份验证通过 | 本机通过，并验证数据库与私有资质文件恢复、Nginx HTTPS 冒烟 |
| M2 目标环境试运行 | Linux、HTTPS、三端网页、备份恢复及运维验收通过 | 本机用测试证书通过 HTTPS 与恢复演练，待目标 Linux 环境验收 |
| M3 真实用户放行 | 数据使用范围、会话与文件权限、业务缺陷及恢复能力经过验收 | 待放行 |

## 2. 构建并登记产物

以下命令从仓库根目录运行。构建环境需 Java 21、Maven 3.9、Node.js 22、npm 和独立测试 MySQL。运行真库测试前设置 TEST_MYSQL_USER、TEST_MYSQL_PASSWORD 和实际需要的 TEST_MYSQL_SERVER。测试账号需要在隔离实例创建和删除库的权限。

```sh
(cd employment-front && npm ci && npm run build && npm run build:demo)
(cd university-student-employment-backend && mvn clean package -DmysqlTests=true)
git rev-parse HEAD
git status --short
```

发布包包含以下内容。已用本机 Java 21、Node 22 运行打包。发布环境只需要运行 JAR 与代理静态产物。

- 前端 employment-front/dist/ 的完整内容，确认 VITE_API_BASE=/api/v1。
- 后端 employment-server/target/employment-server-0.1.0-SNAPSHOT.jar。只上传重新打包的 JAR。
- 对应版本的 schema.sql 和本版本实际需要的迁移脚本。
- 一份发布记录，列出候选版本、源码提交、构建和测试结果、发包时间、JAR 与静态压缩包和 SQL 的 SHA-256。工作区含未提交内容时，须先使用可追溯的发布提交重新构建，或登记独立源码快照及其校验值。

发布目录示例为 /opt/employment/releases/<版本>/，其中含 app.jar 与 web/。使用 /opt/employment/current 指向当前版本。配置与凭据放在 /etc/employment/，持久文件放在 /var/lib/employment/uploads/。部署账号负责修改发布目录，应用账号可读 JAR，Nginx 可读 web/，应用账号可写持久目录。

## 3. 数据库准备

版本发布可使用单独的 Flyway 命令。空库可直接执行迁移；此前建立的正式库先校验并登记基线，再应用后续版本。容器部署、迁移账号和操作顺序见 [持续集成与数据库版本迁移](ENGINEERING-DELIVERY.md)。

### 全新环境

1. 连接确认后的 MySQL 8.0 实例，用数据库管理员创建一个独立的 utf8mb4 数据库。例如 employment_prod。记录实例、端口、库名和时区。目标 MySQL 版本至少应支持本项目的 CHECK 约束。
2. **仅在空库**运行候选版本的完整 schema.sql。检查共建出 20 张表，并抽查简历、投递、面试、改期、通知、账号手机号、会话撤销及校招活动报名和签到的约束。
3. 建立独立的运行账号，授予应用库所需的 SELECT、INSERT、UPDATE、DELETE。迁移及备份权限由各自独立账号持有。运行配置用显式库名，无需 JDBC 自动建库参数。
4. 在隔离演练库可以手动导入 data.sql。正式库只导入获准数据。正式环境的第一个管理员由数据库管理员按下文创建。

```sh
mysql --login-path=employment-migrate employment_prod \
  < university-student-employment-backend/employment-server/src/main/resources/schema.sql
```

命令里的 login path 需要用 mysql_config_editor 在操作机预先配置。事先用 SELECT DATABASE(), @@hostname, @@port, VERSION(); 核对目标。 [当前建表脚本](../employment-server/src/main/resources/schema.sql)

### 升级已有环境

1. 记录当前代码版本和数据库表结构。先将数据库和上传目录恢复到隔离环境。在副本执行下列步骤并复核企业、职位、学生、历史投递和附件。
2. 判断旧库是否已经有多简历字段及第一阶段生成列、唯一键和 CHECK 约束。缺少多简历结构的早期库先确认来源版本，为该版本制定迁移。已完成的第一阶段按实际结构核对。
3. 对已有多简历、尚未升级约束的库执行 stage1-preflight.sql。预检结果应为空。若发现重复默认简历、活跃投递、面试轮次或无默认简历等冲突，先确认业务归属并整理，再运行 stage1-constraints.sql。每条 ALTER 可能单独提交，失败时先检查已生效的表和约束，再决定从哪个步骤继续。
4. 按阶段应用 stage2-history.sql、stage3-notification-outbox.sql、stage4-interview-reschedule.sql。后三个脚本可以重复运行。历史投递的旧简历内容无法由现有数据自动还原，升级后验证旧记录的展示及历史附件访问。
5. 对目标库执行前，停止应用写入并留存一致的数据库与文件备份。迁移后检查表结构、核心记录数、旧附件、新投递快照、改期和站内信。记录执行人、脚本校验值、预检结果和异常。

全新库按最新 schema.sql 建表已含四阶段的结构。已有库基于实际版本选择脚本。 [阶段一说明与预检](../STAGE1.md) · [迁移脚本目录](../employment-server/scripts)

已有库升级前执行 [jwt-revocation.sql](../employment-server/scripts/jwt-revocation.sql)。该迁移可重复执行，新增的表只保存撤销记录的哈希键及过期时间。新版本的刷新令牌只能消费一次，登出记录在进程重启后仍有效。同一次登录轮换出的凭证共享撤销状态。旧版仅保存在内存中的撤销记录无法导入。从已签发令牌的旧版正式环境切换时，可在发布窗口轮换 JWT 密钥，避免旧版撤销的令牌恢复可用。轮换后用户需重新登录。

启用校招日历前，在已有库执行 [recruiting-events.sql](../employment-server/scripts/recruiting-events.sql)。脚本可重复执行，添加校招活动与学生报名两张表。审核通过且未开始的活动会进入首页和日历，正式库按实际活动录入。

升级到含活动提醒和签到的版本时，在正式库及已有演示库执行 [recruiting-event-participation.sql](../employment-server/scripts/recruiting-event-participation.sql)。脚本可重复运行，保留既有报名和活动。提醒发往站内通知，调度器每分钟检查即将在 30 分钟内开始的活动。

企业首次查看投递后满 30 天，定时扫描会将仍未邀约的投递置为失效。旧记录缺少企业查看历史时保留原状态。已经失效的记录按原状态保留，历史纠正需另行核对。

### 手机号登录

已有库在升级后端前执行 [account-phone.sql](../employment-server/scripts/account-phone.sql)。该脚本可重复执行，只新增账号手机号表。学生和企业登录后可在电脑工作台右上角或手机「我的」页面打开「登录手机号」，验证短信和当前密码后绑定一个中国大陆手机号。管理员继续使用用户名和密码。

- 默认 `EMPLOYMENT_SMS_PROVIDER=disabled`。用户名登录及已绑定账号的手机号密码登录可正常使用。
- 本地开发使用 `dev` profile，并设置 `EMPLOYMENT_SMS_PROVIDER=mock`。验证码写入本地后端日志。生产 profile 拒绝启动模拟发送模式。
- Windows 本机可选表单预览。为本地开发后端设置 `EMPLOYMENT_SMS_LOCAL_PREVIEW_KEY`，并将同一个随机的 64 位十六进制密钥保存到工作区 `.campus-runtime/main-runtime/.env.sms-preview`。重载 Windows Nginx 后，8088 和 Vite 的回环地址可以在发码后显示并填入本次测试验证码。访问局域网地址时不启用表单预览。
- 真发短信使用 `EMPLOYMENT_SMS_PROVIDER=tencent`，并设置 `TENCENT_SMS_SECRET_ID`、`TENCENT_SMS_SECRET_KEY`、`TENCENT_SMS_APP_ID`、`TENCENT_SMS_SIGN_NAME` 和 `TENCENT_SMS_TEMPLATE_ID`。地域可通过 `TENCENT_SMS_REGION` 覆盖，默认 `ap-guangzhou`。模板要审核通过，使用一个验证码变量。 [腾讯云发送短信接口](https://cloud.tencent.com/document/api/382/55981)
- 绑定和登录各自有 60 秒重发间隔，每个手机号共用 24 小时 5 次的发送额度。验证码及限额存储在应用进程内，适用于本文的单实例部署。重启后需重新获取验证码。扩容到多实例前，需把验证码、一次性消费和发送限额迁到共享存储。

### 手机扫码演示收件箱

演示环境使用独立的 `demo` profile 和 `inbox` 发码方式。电脑打开 `/demo-sms`，用演示操作密钥创建收件箱。系统分配一个测试手机号和一个学生账号。手机扫码后点击「接收演示短信」，再用电脑打开登录页，在学生工作台右上角绑定测试手机号。手机收件页会刷新验证码。配对二维码只能领取一次，收件箱 20 分钟后失效，单条验证码有效 5 分钟。绑定和登录分别计算 60 秒重发间隔，绑定成功后可以立即获取登录码。演示应用不调用外部短信服务。

**Windows 同一 Wi-Fi 演示。** 前端执行 `npm run build` 和 `npm run build:demo`，后端执行 `mvn package`。从工作区根目录运行下列命令。把示例 IP 换成本机网卡地址。若只在一台电脑上演示，可省略两个参数，分别用两个浏览器窗口打开操作台和配对页面。

```powershell
& .\university-student-employment-backend\engineering\nginx\Start-DemoBackend.ps1 -PublicOrigin 'http://192.168.1.23:8089'
& .\university-student-employment-backend\engineering\nginx\Start-CampusNginx.ps1 -LanAddress '192.168.1.23'
```

首次启动演示后端时使用本地 MySQL 管理员初始化 `employment_sms_demo`，之后使用只访问该库的数据库账号。演示库加载示例业务数据并禁用种子账号，收件箱会按场次创建独立演示学生。Nginx 和本机演示状态保存在工作区的 `.campus-runtime`，构建清理后仍可复用。演示操作密钥在后端脚本输出的 `operator-key.txt`。电脑从 8089 的 `/demo-sms` 开始，8088 是本机正式站预览，代理 8080，演示后端只监听回环 18081。若手机连不上，检查手机和电脑是否在同一网段，并核对 Windows 防火墙对 8089 的入站规则。 [Windows Nginx 配置](nginx/windows.conf.template)

**云服务器预发布环境。** 用独立 MySQL 库和演示账号初始化数据，为演示 Java 进程设置 `DEMO_DB_URL`、`DEMO_DB_USERNAME`、`DEMO_DB_PASSWORD`、独立的 `DEMO_JWT_SECRET`、`DEMO_SMS_OPERATOR_KEY`、`DEMO_PUBLIC_ORIGIN` 和 `DEMO_CORS_ORIGINS`。其中两个 Origin 都填演示 HTTPS 站点地址。启动参数为 `--spring.profiles.active=demo`。将 `dist-demo`、Nginx 代理规则及证书配置到演示子域，通过 IP 白名单或访问代理限制访问。正式站使用 `dist`、`prod` 和自己的数据库。演示收件箱只在演示进程注册，重启演示进程后需要重新配对。 [Linux 演示站配置模板](nginx/demo-linux.conf.example) · [共用代理规则](nginx/campus-site.conf)

在同一台云服务器开演示站时，按以下顺序准备。

1. 创建独立的 `employment_sms_demo` 库和仅访问它的运行账号。新库执行 `schema.sql`，若导入开发样例再停用其中的种子账号。演示操作台创建短期配对所需的学生账号。
2. 使用独立系统用户 `campus-sms-demo`。将 JAR 放在 `/opt/campus-sms-demo/app.jar`，将数据目录建在 `/var/lib/campus-sms-demo`，并把目录属主设为该系统用户。用随机值分别填演示 JWT 和操作密钥，再安装环境文件和 systemd 单元。 [演示环境模板](nginx/sms-demo.env.example) · [systemd 单元模板](nginx/campus-sms-demo.service.example)
3. 将 `dist-demo` 放在 `/srv/employment/demo`，配置演示子域、证书和访问来源。同服务器的演示站共用主站已定义的 `$campus_upgrade` 和代理片段。电脑与扫码手机使用不同出口 IP 时，两者都列入演示访问规则。 [演示站 Nginx 模板](nginx/demo-linux.conf.example)
4. 演示环境先检查公网 HTTPS 和绑号验证码流程。真实短信按现有腾讯云接入填写生产进程环境变量，使用已审核的签名、验证码模板和自有手机号验收发送。真实发送仍由主站独立配置。 [真实短信配置模板](nginx/sms-tencent.env.example)

### 创建第一个正式管理员

正式后端启动时检查 profile、SQL 初始化设置和内置种子账号。混入 `dev` 或 `demo` profile、启用 SQL 自动初始化，或仍存在启用且保留初始密码的内置账号时，服务会停止启动。将 `schema.sql` 用于新建正式库，正式管理员按下文单独创建。

申请一个专用用户名。由操作员使用可信密码管理器生成随机初始密码，用当前应用的 BCryptPasswordEncoder 计算散列。后端自助注册仅限学生和企业。数据库管理员在确认目标库后将散列写入，随后验证正式 HTTPS 登录并核对角色。密码只交给账号持有人。

```sql
INSERT INTO sys_user (username, password, role_key, status)
VALUES ('replace-with-approved-admin-name', '<BCrypt hash from approved password>', 'ADMIN', 1);
```

可在有 Java 21 JDK 的操作机从已构建 JAR 提取依赖，在私有临时目录交互计算散列。以下两条命令在该目录运行。终端交互隐藏原文密码。

```sh
jar xf /path/to/app.jar BOOT-INF/lib
java -cp 'BOOT-INF/lib/*' AdminPassword.java
```

```java
import java.util.Arrays;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AdminPassword {
    public static void main(String[] args) {
        char[] password = System.console().readPassword("New administrator password: ");
        try {
            System.out.println(new BCryptPasswordEncoder().encode(java.nio.CharBuffer.wrap(password)));
        } finally {
            Arrays.fill(password, '\0');
        }
    }
}
```

## 4. 启动后端

使用受操作权限保护的环境文件 /etc/employment/employment.env。下列是占位模板。准备真实值后，文件设置为 root 持有，权限 0600。JWT 密钥用密码学安全随机数生成，例如 openssl rand -hex 32，保存到受保护的配置。DB_URL 按 MySQL 网络和证书设置连接参数。实例位于另一台主机时应验证数据库连接的 TLS 配置。

```ini
DB_URL="jdbc:mysql://127.0.0.1:3306/employment_prod?serverTimezone=Asia/Shanghai"
DB_USERNAME="employment_app"
DB_PASSWORD="<replace>"
EMPLOYMENT_JWT_SECRET="<replace-with-random-value>"
EMPLOYMENT_CORS_ORIGINS="https://employment.example.com"
```

prod 配置关闭自动 SQL 初始化，要求显式数据库配置和 JWT 密钥。应用工作目录及其上级不要放开发机的 secrets.toml 或厂商密钥文件。仅使用合成数据试运行时，可以不配置外部模型密钥，由系统回退至 Mock。使用真实数据前确定哪些输入可以发给外部模型。未批准时可在代理层限制 /api/v1/ai/。 [生产 profile](../employment-server/src/main/resources/application-prod.yml) · [默认与 AI 配置](../employment-server/src/main/resources/application.yml)

创建 employment 系统账号与组，先建立它可写的 /var/lib/employment/uploads/ 和 /var/lib/employment/，再安装 /etc/systemd/system/employment.service。若数据库与应用同机，可按发行版的 MySQL 单元名称加入启动依赖。

```ini
[Unit]
Description=Student Employment Platform
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=employment
Group=employment
WorkingDirectory=/var/lib/employment
EnvironmentFile=/etc/employment/employment.env
ExecStart=/usr/bin/java -Duser.timezone=Asia/Shanghai -jar /opt/employment/current/app.jar --spring.profiles.active=prod --server.address=127.0.0.1 --server.port=8080 --server.forward-headers-strategy=native --employment.file.upload-dir=/var/lib/employment/uploads --springdoc.api-docs.enabled=false --springdoc.swagger-ui.enabled=false --knife4j.enable=false
Restart=on-failure
UMask=0027

[Install]
WantedBy=multi-user.target
```

```sh
sudo systemctl daemon-reload
sudo systemctl enable --now employment
sudo systemctl status employment
sudo journalctl -u employment -n 80 --no-pager
curl -fsS 'http://127.0.0.1:8080/api/v1/jobs?pageNum=1&pageSize=1'
```

检查 JSON 业务码 200。使用监听端口和防火墙核对 8080 只监听回环，3306 限于数据库所在网络。定时任务和会话限流使用的时间和转发地址应与目标配置对应。目标系统需验证代理转发的访客地址及公共网络的限流行为。 [Spring Boot 内嵌服务器配置](https://docs.spring.io/spring-boot/3.3/how-to/webserver.html)

## 5. 同域名 HTTPS 与前端

将站点配置加到 Nginx 的 http 上下文内，例如 nginx.conf 从 conf.d 加载的位置。替换域名和证书路径，准备有效 TLS 证书。Vue 历史路由回退到 index.html，/api/ 保留前缀交给 Spring Boot。站内信建立 WSS 时需显式传递升级头。AI 流式请求需要关闭代理缓冲。 [Nginx WebSocket 代理](https://nginx.org/en/docs/http/websocket.html) · [Nginx HTTP 代理配置](https://nginx.org/en/docs/http/ngx_http_proxy_module.html)

```nginx
map $http_upgrade $employment_connection_upgrade {
    default upgrade;
    '' close;
}

log_format employment_safe '$remote_addr [$time_local] $request_method $uri $status $request_time';

server {
    listen 80;
    server_name employment.example.com;
    return 301 https://employment.example.com$request_uri;
}

server {
    listen 443 ssl;
    server_name employment.example.com;
    ssl_certificate /etc/ssl/employment/fullchain.pem;
    ssl_certificate_key /etc/ssl/employment/privkey.pem;
    root /opt/employment/current/web;
    index index.html;
    client_max_body_size 10m;
    access_log /var/log/nginx/employment.access.log employment_safe;

    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header X-Forwarded-For $remote_addr;

    location = /demo-sms { return 404; }
    location ^~ /demo-sms/ { return 404; }
    location ^~ /api/v1/demo-sms { return 404; }

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
    }
    location /api/v1/ai/ {
        proxy_buffering off;
        proxy_read_timeout 75s;
        proxy_pass http://127.0.0.1:8080;
    }
    location = /ws/notification {
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection $employment_connection_upgrade;
        proxy_read_timeout 90s;
        proxy_pass http://127.0.0.1:8080;
    }

    location ^~ /uploads/ { return 404; }
    location ~ ^/(v3/api-docs|swagger-ui|doc\.html|webjars) { return 404; }
    location /assets/ {
        gzip on;
        gzip_vary on;
        gzip_min_length 1024;
        gzip_types application/javascript text/javascript text/css image/svg+xml;
        expires 30d;
        try_files $uri =404;
    }
    location / {
        try_files $uri $uri/ /index.html;
    }
}
```

WebSocket 认证令牌目前位于查询串，访问日志格式使用 $uri。另查错误日志、外层代理和诊断工具是否会保存查询串。应避开携带令牌的日志转发并限制日志文件权限。简历下载和企业资质预览都走业务接口。已有营业执照按企业资料关联使用，无需搬动上传文件或改写引用。搬迁时一并保留数据库关联和 `uploads/license` 下的文件。历史引用遇到缺失文件时，可由企业重新上传。

```sh
sudo nginx -t
sudo systemctl reload nginx
curl -fsS 'https://employment.example.com/api/v1/jobs?pageNum=1&pageSize=1'
```

在浏览器检查首页、角色页深链接、手机端、WSS、文件上传和授权下载，并记录一次无会话与跨角色访问结果。这里的 Nginx 和 systemd 配置是目标主机模板。本机仅完成 JAR 与 MySQL 的生产 profile 冒烟。

## 6. 上线、备份及恢复

1. **上线前存档。** 记录候选版本、目标库、前一版本、回切配置和当班人。正式升级先停止写入。数据库一致性备份和上传目录用同一停写窗口采集。记录备份时间、大小、校验值和访问权限。上传路径引用由数据库保存，数据库和文件需要配套恢复。
2. **执行并验收。** 确认数据库步骤完成后切换前后端版本。运行本地和 HTTPS 冒烟，再按 UAT-01 至 UAT-05 验收。检查管理员是否能读取发件箱积压及死信，只有确认失败原因后才重排事件。试运行确认公开范围后开放访问。 [手工验收及缺陷关闭条件](QUALITY.md#3-首发手工验收)
3. **回滚应用。** 接口错误率突增、丢写、权限越界、投递流程阻断或无法恢复时停止接收流量。经验证旧应用与当前库兼容时，将前后端一同切回上一版本，重启服务，再跑冒烟。
4. **恢复数据。** 库结构或数据与旧版本不兼容时，将停写点备份恢复到新的数据库及目录，验证记录和附件后切换连接。若已经接收新写入，先封存故障时的数据库和文件，确认可用恢复点和新数据处置。留存恢复耗时、恢复点及验收结果。

运维巡检关注 JVM 与磁盘、数据库连接池、公开职位 API 延迟和错误率、登录及附件异常、通知积压和死信、备份恢复与证书有效期。告警阈值由目标环境试运行数据确定。日志、备份和截图均需遮蔽凭据及简历个人信息。

可用如下命令演练逻辑备份和独立库恢复。先在数据库客户端创建一个全新的恢复库并核对它。备份路径使用受保护目录，确保数据库操作和文件采集期间无业务写入。正式库连接和恢复库连接各自使用受限账号。

```sh
umask 077
mysqldump --login-path=employment-backup --single-transaction \
  --no-tablespaces --set-gtid-purged=OFF employment_prod > employment.sql
tar -C /var/lib/employment -czf employment-uploads.tar.gz uploads
sha256sum employment.sql employment-uploads.tar.gz > SHA256SUMS

sha256sum -c SHA256SUMS
mysql --login-path=employment-restore employment_restore_check < employment.sql
mkdir -p /var/lib/employment-restore-check
tar -xzf employment-uploads.tar.gz -C /var/lib/employment-restore-check
```

用恢复库和恢复目录启动独立服务，核对记录数、授权附件下载及未完成的通知事件，并测量从恢复开始到三端流程恢复所需时间，以及能恢复到哪个业务写入时间点。
