# 功能与技术设计

[回工程总册](README.md) · [测试与缺陷](QUALITY.md) · [部署与运维](DEPLOY.md)

## 1. 角色用例图

箭头连接角色与其主要用例。“公开浏览”也适用于已登录用户。用例权限还要检查对象归属，例如只允许企业查看自己收到的投递。

```mermaid
flowchart LR
    Visitor[访客] --> Public([浏览公开职位与公告])
    Student[学生] --> Resume([维护简历与附件])
    Student --> Apply([搜索匹配与投递])
    Student --> Follow([查看进度与站内信])
    Student --> Respond([确认面试、申请改期、确认 Offer])
    Company[企业] --> Business([提交资质与管理职位])
    Company --> Screen([查看候选人与筛选])
    Company --> Interview([邀请面试、审批改期、录入反馈])
    Admin[管理员] --> Audit([审核企业与职位])
    Admin --> Operate([运营统计、用户状态、AI 配置])
    Admin --> Support([发布公告与处理通知死信])
```

## 2. 主流程活动图

正常路径以管理员审核开场，以学生决定 Offer 收尾。拒绝和超时原因可通过投递时间线区分。

```mermaid
flowchart TD
    A([企业提交资质]) --> B{管理员通过企业审核?}
    B -->|否| A
    B -->|是| C[企业提交职位]
    C --> D{管理员通过职位审核?}
    D -->|否| C
    D -->|是| E[学生选择简历投递，系统保存快照]
    E --> F{企业筛选后继续?}
    F -->|否| G([记录原因并通知学生])
    F -->|是| H[企业邀请面试]
    H --> I[学生确认或申请改期，企业审批]
    I --> J{企业反馈结果}
    J -->|不通过或流程超时| G
    J -->|通过，继续下一轮| H
    J -->|终面通过| K{学生接受 Offer?}
    K -->|接受| L([已录用])
    K -->|拒绝或超时| G
```

## 3. 投递状态图

面试记录独立保存每轮的待确认、已确认和结果。Offer 进度由投递状态表达。下图省略同状态重复读取和仅写日志的事件。

```mermaid
stateDiagram-v2
    [*] --> SUBMITTED
    SUBMITTED --> VIEWED: 企业查看
    VIEWED --> INTERVIEWING: 邀请面试
    SUBMITTED --> WITHDRAWN: 学生撤回
    VIEWED --> WITHDRAWN: 学生撤回
    SUBMITTED --> REJECTED: 企业筛选拒绝
    VIEWED --> REJECTED: 企业筛选拒绝
    SUBMITTED --> EXPIRED: 未查看超时
    VIEWED --> EXPIRED: 未邀约超时
    INTERVIEWING --> OFFER_PENDING: 终面通过
    INTERVIEWING --> REJECTED: 面试淘汰或超时
    OFFER_PENDING --> HIRED: 学生接受
    OFFER_PENDING --> REJECTED: 学生拒绝或超时
    HIRED --> [*]
    REJECTED --> [*]
    WITHDRAWN --> [*]
    EXPIRED --> [*]
```

未查看从投递起计 15 天，已查看未邀约从企业首次查看起计 30 天。缺少查看记录的历史投递保留当前状态。面试邀约确认窗口为 3 天，约定时间后未反馈窗口为 7 天，Offer 确认窗口为 3 天。实际动作受状态、时间和所有权的共同约束。 [超时任务](../employment-server/src/main/java/com/employment/task/TimeoutScanTask.java) · [应用状态接口](../employment-server/src/main/java/com/employment/service/state/ApplicationState.java) · [面试服务](../employment-server/src/main/java/com/employment/service/InterviewService.java)

## 4. 投递与持久通知时序图

业务状态、状态历史、提交快照与应发消息一同提交。投递时捕获的版本是候选人界面的历史依据。通知事务提交后可从站内信拉取，在线连接可收到实时提示。

```mermaid
sequenceDiagram
    actor S as 学生
    participant UI as Vue 投递界面
    participant API as Spring Boot 投递服务
    participant DB as MySQL
    participant W as 通知轮询任务
    participant WS as WebSocket
    S->>UI: 选择简历并提交
    UI->>API: 发送带令牌的投递请求
    API->>DB: 事务内校验职位、学生和投递约束
    API->>DB: 写入投递、快照、状态记录和发件箱
    DB-->>API: 提交成功
    API-->>UI: 返回投递信息
    W->>DB: 读取待投递事件并锁定事件
    W->>DB: 写入站内信并标记 DELIVERED
    DB-->>W: 提交成功
    W-->>WS: 尝试向在线接收人推送
```

## 5. 面试改期状态图

学生提供新时间和原因。同一面试轮次最多一个待审批。审批前原日程继续有效。批准后原轮次的时间更新并确认，地点保留。拒绝保留原日程。已结束、逾期和重复处理无法修改日程。

```mermaid
stateDiagram-v2
    [*] --> PENDING: 学生提交
    PENDING --> APPROVED: 企业批准并更新当前轮次
    PENDING --> REJECTED: 企业驳回
    PENDING --> EXPIRED: 已不满足审批的时间或状态条件
    APPROVED --> [*]
    REJECTED --> [*]
    EXPIRED --> [*]
```

## 6. 通知发件箱状态图

业务事务写入待投递事件。工作线程将站内通知和发件箱状态写入同一事务。失败按 5、10、20、40 秒间隔重试，第五次失败进入死信。管理员可查询失败分类并重新排队。WebSocket 送达与阅读分别由连接状态和已读标记处理。

```mermaid
stateDiagram-v2
    [*] --> PENDING: 业务提交
    PENDING --> PENDING: 本轮失败，安排下次重试
    PENDING --> DELIVERED: 站内信落库成功
    PENDING --> DEAD_LETTER: 达到失败次数
    DEAD_LETTER --> PENDING: 管理员重试
    DELIVERED --> [*]
```

## 7. 投递设计类图

图中显示主流程涉及的 Java 类型及主要协作方向。`ApplicationState` 管理既有状态上的动作。并发胜者由锁、版本校验与数据库约束共同决定。

```mermaid
classDiagram
    ApplicationController ..> ApplicationService : 投递与查看
    ApplicationService ..> ApplicationSnapshotService : 保存快照
    ApplicationService ..> StateFactory : 获取状态策略
    StateFactory ..> ApplicationState : 选择实现
    class ApplicationState {
        <<interface>>
        withdraw(application)
        view(application)
        expire(application)
        confirmOffer(application, accept)
    }
    ApplicationState <|.. SubmittedState
    ApplicationState <|.. ViewedState
    ApplicationState <|.. InterviewingState
    ApplicationState <|.. OfferPendingState
    ApplicationState <|.. TerminalState
    NotificationOutboxDispatcher ..> NotificationOutboxService : 投递与失败处理
    InterviewRescheduleController ..> InterviewRescheduleService : 改期与审批
```

## 8. 数据库逻辑 ER 图

边表示 ID 引用对应的业务关系。当前建表脚本使用主键、唯一键、索引和检查约束。关联对象的存在和归属还由应用检查。早期投递可以没有快照。发件箱与站内通知呈零或一的对应关系，已存在通知可以早于发件箱上线。

```mermaid
erDiagram
    SYS_USER ||--o| STUDENT : student_profile
    SYS_USER ||--o| COMPANY : company_profile
    SYS_USER ||--o{ NOTIFICATION : receives
    SYS_USER ||--o{ NOTIFICATION_OUTBOX : targets
    SYS_USER ||--o{ ANNOUNCEMENT : publishes
    COMPANY ||--o{ JOB : posts
    STUDENT ||--o{ RESUME : maintains
    RESUME ||--o{ RESUME_VERSION : versions
    RESUME ||--o{ RESUME_ATTACHMENT : files
    STUDENT ||--o{ APPLICATION : submits
    JOB ||--o{ APPLICATION : receives
    APPLICATION ||--o| APPLICATION_SNAPSHOT : freezes
    RESUME_VERSION ||--o{ APPLICATION_SNAPSHOT : copied_into
    APPLICATION ||--o{ APPLICATION_STATUS_LOG : records
    APPLICATION ||--o{ INTERVIEW_RECORD : rounds
    INTERVIEW_RECORD ||--o{ INTERVIEW_RESCHEDULE_REQUEST : reschedules
    NOTIFICATION_OUTBOX |o--o| NOTIFICATION : delivers
```

| 数据 | 硬约束或保存规则 |
| --- | --- |
| 默认简历 | 生成列唯一约束限制每位学生最多一份默认。事务保证有简历时补齐默认项。 |
| 投递 | `student_id` 与生成列 `active_job_id` 唯一限制同一职位活跃投递。每日限 10 个，撤回后同职位冷却 7 天。 |
| 面试 | `application_id` 与 `round` 唯一，轮次范围 1–3。改期表生成列限制每轮一个待审批项。 |
| 历史 | 简历 ID 与版本号唯一，投递 ID 对应至多一个快照。文件要和快照引用一起保留。 |
| 站内通知 | 发件箱状态、调度时间、版本及对应的通知 ID 支持并发调度和失败恢复。 |

[数据库建表脚本](../employment-server/src/main/resources/schema.sql)

## 9. 部署拓扑图

这是首发方案。Vue 静态文件由 HTTPS 入口托管，应用和数据库留在受控网络。文件存储是与数据库一起备份的持久目录。配置 AI 时，请求由服务端发往所选提供方。

```mermaid
flowchart LR
    U[浏览器 PC 与移动 Web] -->|HTTPS / WSS| N[Nginx TLS 与前端静态站点]
    N -->|API / WebSocket / SSE| B[Spring Boot 单实例]
    B -->|JDBC| M[(MySQL 8)]
    B -->|只经授权接口访问简历| F[(持久文件目录)]
    B -.->|按配置调用| A[可选 AI 提供方]
    M --> K[(受控备份)]
    F --> K
```

## 10. 代码地图与开发约定

| 位置 | 职责与修改入口 |
| --- | --- |
| [前端路由与页面](../../employment-front/src) | Vue、Vite、Pinia。PC 端使用 Element Plus，移动 Web 使用 Vant。`router` 管路由，`views` 管页面与交互，`api` 管服务调用。 |
| [控制器](../employment-server/src/main/java/com/employment/controller) | `/api/v1` 认证、校验、结构化请求与响应。接口文档可在开发环境查看。 |
| [服务与状态策略](../employment-server/src/main/java/com/employment/service) | 审核、归属、投递与面试状态、事务、快照、发件箱、规则匹配。 |
| [公共模块](../employment-common) · [数据模型模块](../employment-pojo) | 共享枚举、标准响应、异常、DTO、VO、数据库实体和 Mapper。 |
| [任务](../employment-server/src/main/java/com/employment/task) · [AI 接口](../employment-server/src/main/java/com/employment/ai) | 超时扫描、通知轮询、可选模型网关及流式接口。 |
| [资源与建库](../employment-server/src/main/resources) · [增量 SQL](../employment-server/scripts) | 应用 profile、建表、演示种子数据和已有库升级脚本。 |

修改业务时先写清受影响的需求编号、状态和所有权，再同步接口及各端入口。变动数据库约束时同时交付新库建表和已有库迁移方式。涉及投递及通知的写操作需核对取锁顺序、重复请求结果、失败回滚、状态日志和前端展示。
