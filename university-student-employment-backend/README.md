# 大学生就业平台（University Student Employment Platform）

> 本文保留阶段开发记录。当前支持学生、企业、指导老师和管理员。安装与发布请先查阅[项目首页](../README.md)，数据库变更以版本迁移脚本为准。

基于 **Spring Boot 3 + MyBatis-Plus + Spring Security + JWT + WebSocket** 的三角色（学生/企业/管理员）招聘平台。
覆盖三端登录、简历与投递、面试和 Offer、审核、站内通知、规则匹配及 AI 辅助。

从零接手、验收或部署时，可以从[工程总册](engineering/README.md)开始。总册含角色使用指南、需求、设计图、质量与缺陷记录，以及部署和恢复步骤。

## 第四阶段 · 筛选拒绝、面试改期和性能验证

企业可在候选人页拒绝处于「已投递」或「已查看」的投递，原因会保存在状态日志中并随站内通知发送。拒绝与学生撤回同时发生时，投递版本校验保证只有一个状态变更、审计记录和通知可以提交。

学生可在 PC 投递记录或移动端「我的」的面试轮次中申请改期，企业在面试管理的「改期记录」中审批。审批前原安排仍有效。批准后同一轮更新到学生提出的时间并直接确认，地点保留。拒绝保留原安排。已过期、已结束或重复审批的申请无法修改面试。系统保留申请时间、原因、原始和提议时间及审批人。同一轮只有一个待审批申请，跨职位的日程冲突由双方确认。

| 接口 | 权限和行为 |
| --- | --- |
| `PUT /api/v1/applications/{id}/reject` | 接收企业。请求包含 `reason`（1–200 字），返回更新后的投递。 |
| `POST /api/v1/interviews/{id}/reschedule-requests` | 学生本人。请求包含 `proposedTime`（`yyyy-MM-dd HH:mm:ss`）、`reason`（1–200 字）。 |
| `GET /api/v1/interviews/{id}/reschedule-requests` | 学生本人、接收企业、管理员。分页读取本轮历史，已到期的申请返回 `EXPIRED`。 |
| `PUT /api/v1/interview-reschedule-requests/{id}/decision` | 所属企业。请求包含 `approved`，可填写 `note`（最多 200 字）。已处理或过期返回 409。 |

关闭自动建表的已有库需执行 [stage4-interview-reschedule.sql](employment-server/scripts/stage4-interview-reschedule.sql)。脚本可重复运行，只新增改期历史表。开发环境也可通过启用 `schema.sql` 初始化建表。本轮迁移验证使用独立测试库。

### 本机性能验证

2026-11-24 在 Intel Core i5-13500H、31.7 GiB 可见内存的同一台机器上运行 HTTP 客户端、Spring Boot 和 MySQL。每组以固定并发反复发出请求，先独立预热再测量。数据库包含 5,000 个职位和 10,000 条带快照的历史投递。职位列表按 Java 关键词分页，候选人列表读取带快照的分页结果，投递使用不同学生与职位组合并走真实事务及通知队列。两个列表每页 20 条。

Hikari 连接池上限 16。峰值每 10 ms 采样一次，包含后台通知任务使用的连接。使用测试配置提高了 HTTP 限流上限，业务上的每日投递限制仍然生效。以下延迟为客户端观察到的本机 HTTP 往返时间，吞吐量为各组请求数除以该组总耗时。

MySQL 8.0.45 / REPEATABLE-READ, Java 21.0.8, Windows 11, JVM 可用逻辑 CPU 16

| 接口 | 并发 | 请求数 | 请求/秒 | P50 ms | P95 ms | P99 ms | 错误率 | 响应分类 | 活跃连接峰值 | 等待连接峰值 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | ---: | ---: |
| 职位列表 | 8 | 600 | 450.2 | 17.01 | 21.98 | 29.05 | 0.00% | {OK=600} | 9 | 0 |
| 候选人列表 | 8 | 600 | 289.8 | 26.15 | 39.07 | 48.18 | 0.00% | {OK=600} | 8 | 0 |
| 创建投递 | 8 | 480 | 138.1 | 52.94 | 114.91 | 150.21 | 0.00% | {OK=480} | 10 | 0 |
| 职位列表 | 16 | 600 | 660.2 | 21.55 | 34.69 | 60.35 | 0.00% | {OK=600} | 14 | 0 |
| 候选人列表 | 16 | 600 | 468.8 | 31.69 | 51.56 | 72.64 | 0.00% | {OK=600} | 15 | 0 |
| 创建投递 | 16 | 480 | 234.8 | 63.14 | 116.91 | 146.88 | 0.00% | {OK=480} | 16 | 2 |

六组共计 3,360 个正式样本，HTTP 和业务错误均为 0。创建投递的 P95 在三类操作中最高。16 并发投递时，采样发现连接数触及 16 的上限，并出现最多 2 个等待连接的线程。这组结果可作为本机基线。若需要定位写入延迟，还需要分别测量职位锁、学生锁和事务各环节的耗时。

复跑时从本目录执行下列命令。环境变量 `TEST_MYSQL_USER`、`TEST_MYSQL_PASSWORD` 使用有建库和删库权限的测试账号，`TEST_MYSQL_SERVER` 默认指向本机 MySQL。测试启动随机回环端口并在结束时清理独立的随机命名测试库，结果写入 `employment-server/target/stage4-performance.md`。

```powershell
mvn test '-DperformanceTests=true' '-Dtest=MySqlRecruitingPerformanceTest' '-Dsurefire.failIfNoSpecifiedTests=false'
```

验证包括 171 项后端功能测试（含 52 项真实 MySQL 场景），以及单独运行的真实 HTTP 压测与筛选、改期流程验证。

## 第三阶段 · 可靠站内通知

投递、面试、审核等操作将业务变更和通知事件写入同一个事务。服务启动后默认每秒扫描到期事件，每批最多 50 条。每条事件单独加锁，在同一个短事务中写入站内通知并保存通知 ID。进程在提交前中断时，数据库会回滚本次写入，事件保持待处理。其他实例读到同一事件时会在锁内重新确认状态和版本，因此同一事件只生成一条站内通知。

落库失败后按 5、10、20、40 秒间隔重试，第五次失败进入 `DEAD_LETTER`。管理员可以重新排队，系统记录重试次数、最后操作人和操作时间。`DELIVERED` 表示站内通知已落库。WebSocket 在提交后尽力推送，用户是否已读仍由通知中心管理。多实例部署时，WebSocket 会话由各自实例维护，用户重新加载通知中心即可读取已落库的消息。

| 管理员接口 | 用途 |
| --- | --- |
| `GET /api/v1/admin/notification-deliveries?status=DEAD_LETTER&pageNum=1&pageSize=10` | 分页查看事件。状态可选，支持 `PENDING`、`DELIVERED`、`DEAD_LETTER`。`PENDING` 包含尚未开始和等待重试，时间字段为 UTC。响应包含错误分类和通知 ID，隐藏通知正文。 |
| `POST /api/v1/admin/notification-deliveries/{id}/retry` | 将 `DEAD_LETTER` 事件重新排队并重置本轮失败次数。不存在返回 404，其他状态返回 409。 |

关闭了自动建表的环境，部署前执行 [stage3-notification-outbox.sql](employment-server/scripts/stage3-notification-outbox.sql)。脚本可重复运行，保留已有站内通知。开发库启用自动建表时由 `schema.sql` 创建表。可通过 `employment.notification-outbox.poll-delay-ms` 调整扫描间隔。

2026-11-21 验证通过 153 项全量测试（其中 43 项连接真实 MySQL），以及 1 项定时调度专项。测试覆盖事务回滚、另一处理器接手积压事件、并发去重、分级重试、管理员鉴权和迁移保留旧通知。

## 第二阶段 · 投递简历快照与版本历史

每次新投递在同一个事务中保存简历版本、附件清单、学生资料、职位资料和企业名称。投递与简历写入共用学生行锁。新建简历、保存内容和上传附件时追加版本。已有简历首次编辑、上传附件或删除前会先记录基线。版本号按简历递增。

学生可在 PC 简历管理页打开「历史版本」，浏览简历内容并下载对应附件。企业候选人预览显示投递版本和全部随附 PDF。删除当前简历后，历史接口仍可按简历 ID 或投递 ID 读取记录。

| 接口（`GET /api/v1`） | 可访问者 | 返回内容 |
| --- | --- | --- |
| `/applications/{id}/resume-snapshot` | 学生本人、接收企业、管理员 | 投递时的简历及资料。旧投递返回 `snapshotAvailable: false` |
| `/applications/{id}/resume-snapshot/attachments/{attachmentId}/download` | 学生本人、接收企业、管理员 | 此次投递包含的附件 |
| `/resumes/{id}/versions?pageNum=1&pageSize=10` | 学生本人、管理员 | 版本摘要，按版本号倒序分页 |
| `/resumes/{id}/versions/{number}` | 学生本人、管理员 | 指定版本的内容与附件清单 |
| `/resumes/{id}/versions/{number}/attachments/{attachmentId}/download` | 学生本人、管理员 | 此版本包含的附件 |

存量库可执行 [stage2-history.sql](employment-server/scripts/stage2-history.sql)。脚本仅新增 `resume_version` 和 `application_snapshot`，可重复执行，保留已有投递记录。启用 `schema.sql` 自动初始化的环境也会创建这两张表。旧投递无法还原时，企业预览明确显示缺少历史快照。此次仅在独立测试库执行迁移验证。

历史附件复用上传时生成的文件路径。部署时需将私有上传目录随数据库一起备份，并保留被历史版本引用的文件。应用会在上传事务回滚后清理本次写入的文件。

2026-11-21 核对结果为 133 项后端测试全部通过，其中 32 项使用真实 MySQL。覆盖旧库升级、快照权限、跨投递附件隔离、并发编辑与删除、事务及磁盘回滚。MySQL 测试运行方式见 [STAGE1.md](STAGE1.md#测试)。

## 第一阶段质量验证与安全边界（2026-11-16 核对）

**第一阶段交付已完成**：简历事务与学生行锁、三项唯一约束、MySQL 并发及存量表升级验证。执行 `mvn test '-DmysqlTests=true'`，100 项测试全部通过，其中 15 项使用 MySQL 8.0.45 / REPEATABLE READ。运行凭证、测试库隔离和升级步骤见 [STAGE1.md](STAGE1.md)。已有业务库尚未应用约束升级脚本。

在本目录运行 `mvn test`；或在前端目录运行 `npm run check` 同时检查前后端。首次运行需要下载测试依赖。默认检查使用 H2、临时附件目录和模拟数据；显式启用 `mysqlTests` 后才连接 MySQL 并创建独立测试库。

上一轮基线：73 项测试通过，0 失败、0 错误、0 跳过。其中新增 17 项覆盖文件访问、并发投递、通知事务及 JWT 唯一标识；前端类型检查和生产构建亦通过。

新增回归覆盖：

- 匿名及各角色不能直接访问简历静态路径；学生本人、收到投递的企业及管理员可通过下载接口访问，其他学生/企业被拒绝。
- 公开执照仍可预览，不能通过执照目录遍历到简历。
- 同一学生并发投递不同职位不能超过日额度，同一职位不能重复产生进行中的投递；回滚不占用额度。
- 业务回滚时不会留下对应的通知。当前的落库和重试规则见第三阶段说明。
- 每次签发 JWT 都包含独立的随机 `jti`，避免同秒签发相同凭证，旧 Refresh Token 加入黑名单不会使新凭证同时失效。

投递按“学生行锁 → 职位行锁 → 业务校验 → 写入”执行。第一阶段已在 H2 与真实 MySQL 上验证简历和投递竞争场景；这些正确性测试不代表负载测试或吞吐量保证。

上传目录由应用私有存储。企业本人和管理员通过 `GET /api/v1/companies/{id}/license` 预览营业执照。当前简历附件通过 `/api/v1/files/{id}/download` 下载，历史附件使用上表中的地址。

## 一、技术栈

| 层 | 技术 |
| --- | --- |
| 后端 | Java 21、Spring Boot 3.3、MyBatis-Plus 3.5.7、Spring Security、JWT(jjwt)、WebSocket、Spring Validation |
| 数据库 | MySQL 8.0（utf8mb4，`schema.sql` + `data.sql` 幂等初始化） |
| 文档 | springdoc-openapi（Swagger UI） |

## 二、快速启动

1. 准备 MySQL 8.0（默认使用本机 3306），将 `employment-server/.env.example` 复制为同目录的 `.env.local`。填写 `DB_USERNAME`、`DB_PASSWORD` 和独立生成的 `EMPLOYMENT_JWT_SECRET`（至少 32 字节）。也可直接传入同名环境变量。请先创建独立空库 `employment_dev`，使用开发配置启动时会在该库安装本地样例数据。
2. 启动：
   ```bash
   mvn -DskipTests package
   java -jar employment-server/target/employment-server-0.1.0-SNAPSHOT.jar --spring.profiles.active=dev
   ```
3. Swagger 接口文档：<http://127.0.0.1:8080/swagger-ui.html>

### 预置账号（密码均为 `123456`）

| 角色 | 用户名 | 说明 |
| --- | --- | --- |
| 管理员 | `admin` | 审核企业/职位、用户封禁、发布公告 |
| 学生 | `student1` | 已预置简历；可投递/撤回/确认面试与 Offer |
| 企业 | `company1` / `company2` | 资质已审核；各有已审核职位（共 5 个） |

## 三、统一规范

- 统一前缀 `/api/v1`；统一响应体 `{ code, message, data }`，`code=200` 成功。
- 认证：`Authorization: Bearer <accessToken>`；Access Token 2 小时，Refresh Token 7 天。
- 分页：请求 `pageNum/pageSize/sortField/sortOrder/keyword`，返回 `{ list, total, pageNum, pageSize }`。
- 错误码：`400/401/403/404/409/429/500`，业务码 `1001 每日限额`、`1002 冷却期`、`1003 邀约超时`、`1004 状态不允许`。
- 高频接口限流（登录/投递/邀约）：每 IP 每分钟 10 次，超限 429。
- 文件：简历附件支持 PDF，营业执照支持 PDF、JPG、PNG、WEBP，单文件最多 5MB。文件以 UUID 命名并私有存储，预览和下载由业务接口鉴权。

## 四、核心接口一览（P0）

| 模块 | 接口 |
| --- | --- |
| 认证 | `POST /auth/login`、`POST /auth/register`、`POST /auth/refresh`、`GET /auth/me` |
| 职位 | `GET /jobs`（公开，仅已审核）、`GET /jobs/{id}`、`POST /jobs`、`PUT /jobs/{id}`、`GET /company/jobs` |
| 简历 | `GET /resumes/me`、`PUT /resumes/me` |
| 文件 | `POST /files/upload`（学生简历附件）、`POST /files/upload-license`（企业执照）、`GET /files/{id}/download`（鉴权） |
| 投递 | `POST /applications`、`GET /applications`、`GET /applications/{id}`、`PUT /applications/{id}/withdraw`、`PUT /applications/{id}/view`、`PUT /applications/{id}/offer/confirm`、`GET /company/applications` |
| 面试 | `POST /interviews/{applicationId}/invite`、`PUT /interviews/{id}/confirm`、`PUT /interviews/{id}/feedback`、`GET /interviews/records/{applicationId}` |
| 通知 | `GET /notifications`、`GET /notifications/unread-count`、`PUT /notifications/{id}/read`、`PUT /notifications/read-all` |
| 企业 | `GET /companies/me`、`PUT /companies/{id}`、`PUT /companies/{id}/resubmit`（驳回重提） |
| 公告 | `GET /announcements`、`GET /announcements/{id}`（公开） |
| 管理员 | `GET /admin/companies`、`PUT /admin/companies/{id}/audit`、`GET /admin/jobs`、`PUT /admin/jobs/{id}/audit`、`GET /admin/users`、`PUT /admin/users/{id}/status`、`POST /admin/announcements` |
| WebSocket | `ws://localhost:8080/ws/notification?token=<JWT>`（单向推送未读红点） |

## 五、已实现的 P0 业务规则

1. **三层防重**：业务校验（事务 + `FOR UPDATE` 行锁）+ 乐观锁（`@Version`，冲突 409）+ 普通索引辅助查询；application 表**不设唯一索引**（方案 V7）。
2. **受限投递**：每日限 10（1001）；同一职位活跃投递去重（1004）；撤回后 7 天冷却（1002）；仅 SUBMITTED/VIEWED 可撤回。
3. **固定多轮面试**：初试(1)→复试(2)→终面(3)，一轮一条记录（新轮次 INSERT 新行）；PASS 自动推进下一轮，终面 PASS 自动发 Offer；FAIL 流程终止（企业淘汰）。
4. **Offer 确认闭环**：OFFER_PENDING → 接受 HIRED / 拒绝 REJECTED(学生拒绝)。
5. **单级审核 + 驳回重提**：企业资质与职位 PENDING→APPROVED/REJECTED（驳回附理由），企业修改后 `resubmit` 重提；状态变化站内通知落库。
6. **状态流转日志**：每次流转写 `application_status_log`（操作人/角色/原因）。
7. **文件下载鉴权**：学生只能下自己的附件；企业只能下投递到本公司职位的附件（企业 A 下企业 B 的简历 → 403）；管理员全量。
8. **站内通知**：落库 + WebSocket 单向推送未读红点（P0 同步实现，P1 可重构为 Spring 事件 + @Async）。

## 六、演示脚本（curl 示例）

```bash
# 1. 登录（三端用同一接口）
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"student1","password":"123456"}'
# 2. 学生投递（用返回的 accessToken）
curl -X POST http://localhost:8080/api/v1/applications \
  -H "Authorization: Bearer <token>" -H "Content-Type: application/json" \
  -d '{"jobId":1}'
# 3. 企业查看收到的投递并标记已查看
curl -X PUT http://localhost:8080/api/v1/applications/1/view -H "Authorization: Bearer <companyToken>"
# 4. 企业发面试邀约 -> 学生确认 -> 企业反馈 PASS（自动推进/发Offer）-> 学生接受 Offer
```

## 七、AI 网关（批次 1.5，com.employment.ai）

三个 SSE 端点 + **四厂商降级链**，**不填 Key 也能开箱即跑**（自动收敛为 Mock）。

| 端点 | 角色 | 说明 |
| --- | --- | --- |
| `POST /api/v1/ai/resume/diagnosis` | STUDENT | **零传参**，后端自读简历拼 prompt |
| `POST /api/v1/ai/job-description` | COMPANY | 流式输出含【职位描述】/【任职要求】标记 |
| `POST /api/v1/ai/chat` | 三端 | 无状态对话，客户端仅可传 user/assistant 角色 |
| `GET/PUT /api/v1/admin/ai/provider` | ADMIN | 模型热切换（AUTO/FREE_FIRST/DEEPSEEK/MIMO/**SENSENOVA**/MOCK） |

**降级链**：`DeepSeek →（首 token 前失败/超时 → 静默切）→ 小米 MiMo → SenseNova → Mock`。
两条铁律：① 降级只发生在"尚未向客户端吐出任何字"之前，客户端无感知；
② 已开始输出才失败 → 只能推 error 帧终止（换厂商会导致文字重复）。

页面上商汤通道显示为 **SENSENOVA**，模型是 `sensenova-6.8-flash-lite`。已有 `glm_key` / `AI_GLM_KEY` 仍指向商汤，也可设置 `AI_SENSENOVA_KEY` 覆盖。

管理员的「免费优先」按 **SenseNova → GLM → 魔搭 → Mock** 尝试，跳过未配置的厂商，不回落到付费模型；「性能优先」不变。智谱使用 `glm-4.7-flash`，密钥写入后端私有配置 `[ai] zhipu_key` 或环境变量 `AI_ZHIPU_KEY`。魔搭令牌用 `[ai] modelscope_key` 或 `AI_MODELSCOPE_KEY`；默认模型 `Qwen/Qwen3.8-Flash-Next`，可用 `AI_MODELSCOPE_MODEL` 覆盖。魔搭账号需完成平台要求的阿里云绑定。管理端标为已配置表示有 Key，不等于上游已授权。

**帧协议**（与前端 `api/ai.ts` 逐帧对应）：

```
data:{"provider":"DEEPSEEK"}   ← 首帧：实际服务方
data:{"delta":"你"}            ← 增量（打字机数据源）
data:[DONE]                    ← 正常结束
event:error + data:{"message":"..."}  ← 失败终止
```

### 密钥配置（推荐：本地密钥文件，无需环境变量）

按"Python 项目里 `.streamlit/secrets.toml`"的思路实现：
**启动时自动读取本地密钥文件并注入配置**，代码与仓库零明文。

| 方式 | 位置 | 说明 |
| --- | --- | --- |
| **secrets.toml**（推荐） | `employment-server/secrets.toml` | 复制 `secrets.example.toml` 后填值；已被 gitignore |
| **工作区密钥文件** | 工作区根的 `glm-keys.txt` | **单行裸 Key 即可**（也兼容 `AI_GLM_KEY=xxx`）；加载器会逐级向上搜索到它 |
| 环境变量（兼容） | `AI_DEEPSEEK_KEY` / `AI_MIMO_KEY` / `AI_GLM_KEY` | CI/容器用；**优先级高于文件**，会覆盖 |

启动日志会打印实际加载了哪些文件与键名：

```
[secrets] 已加载本地密钥: ...\employment-server\secrets.toml + ...\glm-keys.txt
          -> AI_DEEPSEEK_KEY, AI_MIMO_KEY, AI_GLM_KEY（无需设置环境变量；生产可用环境变量覆盖）
AI 网关就绪：模式=FREE_FIRST 可用厂商={DEEPSEEK=true, MIMO=true, SENSENOVA=true, MOCK=true}
```

实现见 `config/SecretsEnvironmentPostProcessor`，三个要点：
① 用 `EnvironmentPostProcessor`（在容器刷新**之前**执行），否则自动配置会先按空值解析完占位符；
② 属性源 `addLast` 排在环境变量之后，保证"环境变量 > 文件"的优先级；
③ 手写极简 TOML 子集解析 + `AI_` 前缀白名单，零额外依赖且防止被当成任意配置注入通道。

### SenseNova（原 GLM 通道）接入要点

接口兼容 OpenAI 的 `/chat/completions`，所以没有新写客户端，只换了地址、模型名和密钥。

```yaml
glm:
  base-url: https://token.sensenova.cn/v1
  model: sensenova-6.8-flash-lite
  api-key: ${AI_GLM_KEY:}
  disable-thinking: true
  max-tokens: 2048
```

官方文档：<https://github.com/OpenSenseNova/SenseNova6.8/blob/main/API.md>。
流式增量里可能先出现 `reasoning`，现有解析只取 `delta.content`，思考过程不会显示给用户。

### 新增任意 OpenAI 兼容厂商的成本

**零代码**——`OpenAiCompatProvider` 是通用客户端，`AiProperties.Vendor` 只需三个参数
（baseUrl/model/apiKey）；只有厂商有**私有请求参数**时才用两个可选开关
（`disableThinking` / `maxTokens`），这正是"策略可替换、扩展靠配置"的收益。

### ⚠️ 四个踩坑记录（改 AI 模块前务必先读）

1. **不要用 `SseEmitter`**：本工程实测其 `complete()` 无法关闭 HTTP 连接——
   客户端能收到 `data:[DONE]` 但 TCP 永不 FIN，`curl` 要等 `--max-time`、
   Node 的 `res.text()` 永久挂起。改用 `StreamingResponseBody` 直写 OutputStream。
2. **必须直接返回 `StreamingResponseBody`**，不能包成 `ResponseEntity<...>`：
   只有 `StreamingResponseBodyReturnValueHandler` 认识它，包一层会落到
   `HttpMessageConverter`，结果是 200 + **空响应体**且不报任何异常。
3. **推流要在 lambda 内同步等到结束**：lambda 一返回 Spring 就结束异步请求并关闭响应。
   写成"submit 到线程池后立即返回"或用响应式 `subscribe()`（非阻塞、立即返回），
   都会得到空响应体（日志表现为 `frames=0`，随后打印
   `Response not usable after async request completion`）。
   故用 `FutureTask + get()` 承载，网关内部则用 `blockLast()` 而非 `subscribe()`。
4. **校验失败要同步写错误响应、不要抛异常**：异步返回值路径上的异常不进
   `@ControllerAdvice`；而抛 `ResponseStatusException` 又会被本工程
   `GlobalExceptionHandler` 的 `@ExceptionHandler(Exception.class)` 抢先兜成 500
   （实测 403/400/429 全部变 500）。`AiController.writeError()` 直接写状态码与
   统一响应体并返回 `null`（`RequestResponseBodyMethodProcessor` 对 null 直接跳过）。

另外两项必要配置：
- `spring.mvc.async.request-timeout: 90s`（默认 30s，短于 AI 总预算 60s 会被掐断）；
- `SecurityConfig` 中 `shouldFilterAllDispatcherTypes(false)`——异步再派发时
  SecurityContextHolder 已清空、JWT 过滤器不重放，STATELESS 下再派发会被判定未认证。

---

## 八、P1/P2 规划（预留）

- P1：状态模式重构、多轮面试超时自动流转（Spring Task 每日 2 点）、智能匹配策略、WebSocket 强化。
- P2：ECharts 数据看板、JUnit 5 + Mockito、Caffeine 缓存、并发测试、SRS/HLD/LLD 文档、UML 全图。

## 九、目录结构

```
src/main/java/com/employment
├── common/        # Result/PageResult/ResultCode/枚举/全局异常/工具
├── config/        # Security/MyBatisPlus/CORS/限流/WebSocket 配置
├── controller/    # REST 控制器（10 个）
├── dto/ vo/       # 请求/响应模型
├── entity/        # 11 张表实体（@Version 乐观锁）
├── mapper/        # MyBatis-Plus BaseMapper
├── security/      # JWT 工具/过滤器/LoginUser
├── service/       # 业务逻辑（投递三层防重、面试轮次流转等）
└── ws/            # 站内通知 WebSocket 处理器
src/main/resources
├── application.yml
├── schema.sql     # 建表（幂等）
└── data.sql       # 初始数据（幂等）
```
