# 校园直聘 · 前端（employment-front）

> 本文保留阶段开发记录。当前支持学生、企业、指导老师和管理员。安装与发布请先查阅[项目首页](../README.md)，数据库变更以版本迁移脚本为准。

面向高校学生的求职全流程平台前端：学生求职 ↔ 企业招聘 ↔ 管理端治理。

- **技术栈**：Vue 3 + TypeScript + Vite 6 + Pinia + Vue Router 4
- **PC UI**：Element Plus（按需引入）　**H5 UI**：Vant 4（按需引入）
- **后端**：`../university-student-employment-backend`（Spring Boot 3.3，端口 8080）

---

## 快速开始

```bash
npm ci
npm run dev          # http://127.0.0.1:5173（已配置 /api、/uploads、/ws 代理到 8080）
npm run typecheck    # vue-tsc --noEmit
npm run build        # 类型检查 + 生产构建，产出 dist/
npm run check        # 前端构建 + 后端全量测试（需 Java 21 和 Maven）
```

后端需先启动：在 `university-student-employment-backend` 下
`mvn -DskipTests install` 一次，然后 `cd employment-server && mvn spring-boot:run`。

**AI 功能**：把 Key 填进 `employment-server/.env.local`（模板见 `.env.example`），
启动前注入环境变量即可启用真实模型；**不填也能跑**，降级链自动收敛为 Mock。
PowerShell 注入方式：

```powershell
cd employment-server
Get-Content .env.local | ForEach-Object {
  if ($_ -match '^\s*([A-Z_]+)=(.*)$') { Set-Item "env:$($matches[1])" $matches[2].Trim() }
}
mvn spring-boot:run
```

演示账号：`admin/123456` · `student1/123456` · `company1/123456`

> ⚠️ 注意密码是 **123456 而不是 admin123**：`data.sql` 里 admin 的 BCrypt 密文
> 与 student1、company1 完全相同，实测 `admin/admin123` 返回 401。
> 开发文档与 `API文档.md §13.5` 都写错了，以数据库为准。

---

## 当前验证与维护边界（2026-11-16 核对）

`npm run check` 是当前质量检查入口：先运行 TypeScript 检查和 Vite 生产构建，再运行后端测试；任一步失败立即返回非零退出码。下方历史批次记录仅用于了解开发过程，不能替代当前代码的检查结果。

本轮最终记录：TypeScript 检查与 Vite 构建通过；后端 73 项测试通过，0 失败、0 错误、0 跳过。移除确认弹窗中的 HTML 字符串渲染后，前端再次构建通过，用户填写的名称和文件名按纯文本显示。

- 简历诊断、简历已读率面板、移动端面试练习已拆为独立组件；离开页面会取消诊断/练习的流式请求。
- 简历已读率只比较观察到的数据，不证明 AI 修改的因果效果；至少 3 次投递只是展示门槛，不代表统计显著。
- 简历附件仅通过带身份凭证的 `/api/v1/files/{id}/download` 获取；只有执照预览使用 `/uploads/license/**`。
- 本轮验证覆盖构建和后端自动化测试，不等同于浏览器端到端验收、真实模型测试或生产 MySQL 压测。
- Vite 仍有混合静态/动态导入及大分块提示，不影响构建通过，后续可根据加载性能测量优化。

## 交付进度

| 批次 | 内容 | 状态 |
| --- | --- | --- |
| 一 | 基建：刷新队列 / 守卫分流 / 色板 / WS 重连 / SSE 解析 / 三端骨架 | ✅ |
| 1.5 | **后端 AI 网关**：三端点 SSE + 双厂商降级链 + Mock + 限流 + 热切换 | ✅ |
| 二 | 门户 3 页（首页/职位大厅/职位详情）+ 双栏登录注册 + 主题色打通 | ✅ |
| 三 | 学生端 7 页（简历双轨 + AI 诊断 + 匹配可视化 + 8 状态流水 + 红点通知） | ✅ |
| 四 | 企业端 6 页（AI 生成 JD 双标记流式 + 查看即流转 + 三轮面试 + Offer 只读台） | ✅ |
| 五 | 管理端 5 页（ECharts 五图看板 + 双审核 + 封禁防自锁 + AI 四态热切换） | ✅ |
| 六 | H5 6 页（Vant：逻辑层 100% 复用 / List 无限滚动 / 设备适配提示） | ✅ |
| 七 | 种子数据 + 27 项回归核验 + 彩排清单 | ✅ |
| 七+ | **需求补齐与缺陷修复**：AI 助手浮窗 / 匹配雷达图 / H5 三项交互 / 看板缓存失效 / 超时契约 | ✅ |

**26 条路由全部指向真实页面组件**，骨架期的 `views/Placeholder.vue` 已删除。

### 批次七+ 补齐的文档需求（两轮独立审计的结论）

对 5 份规格文档做了"逐条需求 × 源码"的独立审计（共核对 137 项），
补掉了此前被静默遗漏的整块功能：

| 补齐项 | 文档出处 | 说明 |
| --- | --- | --- |
| **AI 求职助手浮窗** | 前端方案 §三/§六 | 此前 `/ai/chat` 是**死代码**（端点已备、无 UI 调用）。现挂在 `App.vue` 的 `<router-view>` 之外：三端常驻、跨路由不重建、3 条预置提示词、localStorage 持久化最近 10 条、真实流式 + provider 徽章 |
| **匹配画像雷达图** | 前端方案 §一/§五/§九.3 | `useChart` 增注册 `RadarChart`；学生端匹配页新增雷达卡 + **口径说明条** |
| **H5 NoticeBar 滚动公告** | 6.md 自检 1 | 首页改用 `van-notice-bar` 滚动播报（保留点击看全文） |
| **H5 排序下拉 + 吸顶** | 6.md 自检 4 | `van-dropdown-menu` + `van-sticky`；切排序**重置分页后重拉**，实测按薪资降序生效 |
| **H5 首页搜索词传递** | 6.md Home.onSearch | 首页搜索框由只读改为可输入，回车带 `?kw=` 跳列表页，列表页 `onMounted` 回填 |
| **公告字段上限** | 5.md | 标题 100→**200**、内容 1000→**10000**（原先比文档更严，长公告录不进去） |
| **超时策略单一来源** | — | 新增 `TimeoutPolicy` 常量类，定时任务与接口校验共用，避免两处口径漂移 |

### 🔧 批次七+ 修复的后端缺陷（4 个）

| 缺陷 | 位置 | 症状与修复 |
| --- | --- | --- |
| **邀约确认无超时校验，1003 从未返回** | `InterviewService.confirm` | `1003` 是唯一定义却从未抛出的业务码。逾期后学生仍能"确认成功"；若定时任务已跑过则变成语义不符的 1004。已加超时判定并按 `TimeoutPolicy` 抛 1003。实测：`HTTP 400 code=1003 面试邀约已超时（超过 3 天未确认）` |
| **统计缓存从不失效** | `StatisticsService` + `CacheConfig` | 五个 `@Cacheable` 却**全仓无一处失效**：管理员刚审完职位，看板最长 5 分钟不变。新增 `StatisticsCacheEvictor`，在职位发布/修改/审核、企业审核、用户封禁后主动清缓存；TTL 由 5 分钟收紧到 60 秒兜底。实测审核后 `totalJobs` **立即** +1 |
| **漏斗口径不单调** | `StatisticsService.recruitmentFunnel` | 原口径是"**当前**处于该状态的数量"，遇到跨状态跳跃必然"漏斗上开口"：实测 `面试中 47 → 待确认Offer 10 → 已录用 39`，答辩现场一眼就被看出问题。改为经典漏斗语义"**到达过**该阶段（含之后）的数量"，实测 `338 → 200 → 97 → 49 → 39` 严格单调 |
| **未知 reject_reason → 500** | `ApplicationService.processTimeout` | `RejectReason.valueOf(null/未知值)` 抛 `IllegalArgumentException`，被全局兜底成 **HTTP 500**。改为查表 + 原文兜底，最坏只是文案不优雅 |

### 📌 审计中发现但**有意未改**的契约不一致（详见 `docs/接口契约核验报告.md`）

| 项 | 现象 | 为何不改 |
| --- | --- | --- |
| `spring.jackson.date-format` 也作用于**反序列化** | `POST /interviews/{id}/invite` 拒收 ISO 的 `2026-11-20T14:00:00`，只收空格分隔的 `2026-11-20 14:00:00`。前端 `el-date-picker` 用 `value-format="YYYY-MM-DD HH:mm:ss"` 恰好匹配，**自有前端不受影响** | 改全局日期格式会波及其他所有 DTO；改为**让报错可自救**：`GlobalExceptionHandler` 识别到 `LocalDateTime` 就明确提示正确格式（原提示是误导性的"请检查 JSON 结构"） |
| `admin/admin123` vs `admin/123456` | `data.sql` 的 BCrypt 密文实跑 `matches("123456")=true`、`matches("admin123")=false`；`API文档.md` 写成 `admin123` | 属**文档笔误**，代码与 `data.sql` 一致；改密码会影响既有演示环境，故只记录 |
| `/admin/ai/provider` 不套 `Result` 信封 | 唯一直接返回 `{"mode":...}` 的管理端点 | 前端 `adminAiApi` 已按真实结构适配；改动需同时动前后端，收益低于风险 |

### 存在但**有意如此**的差异

- **AI 助手只存最近 10 条对话**：后端 `MAX_HISTORY` 只取末尾 10 条，多传无意义，也避免 localStorage 膨胀。
- **只存 user/assistant 两种角色**：后端 `buildChatJob` 会过滤其他角色（**提示词注入防线**），前端同样不存 `system`。
- **未登录不发 `/ai/chat`**：否则必然 401（与批次六踩过的"401 把用户踢走"同类问题）。
- **雷达图只画五轴且标注来源**：后端实际只有**两维**打分（专业 40 + 技能 60），
  文档 §九 的"五维匹配"并未实现。前两轴用后端真实分值，
  后三轴（简历完善度/投递活跃度/面试进展）明确标注为前端推导的求职状态指标——
  **宁可少画，也不画假数据**。

---

## 批次六交付范围（H5 六页）

| 页面 | 文件 | 亮点 |
| --- | --- | --- |
| H5 首页 | `views/mobile/Home.vue` | 渐变品牌头 + 数据横幅 + 四宫格入口 + 公告弹层 + 职位卡 |
| H5 职位列表 | `views/mobile/Jobs.vue` | 🎤 `van-list` 无限滚动 + `van-pull-refresh` 下拉刷新 + 搜索 |
| H5 职位详情 | `views/mobile/JobDetail.vue` | 底栏固定 CTA + 角色感知四形态 + 投递确认弹窗 |
| H5 登录注册 | `views/mobile/Login.vue` | Vant Field 表单 + 演示账号 + 企业名称必填 + redirect 回跳 |
| H5 我的 | `views/mobile/Profile.vue` | 投递统计 / 投递+撤回+Offer 决策弹层 / 面试进度懒加载 / 通知徽章 / 企业引导回 PC |
| H5 简历预览 | `views/mobile/ResumePreview.vue` | 三段只读 + 附件鉴权下载 + PC 编辑引导 |
| H5 状态标签 | `components/mobile/StatusTagM.vue` | 与 PC `StatusTag.vue` **共享 STATUS_THEME 单表** |

### 🎤 本批次核心命题的可验证结论：逻辑层 100% 复用

本批次**零新增 API / Store / 工具函数**。用脚本列出 H5 六页 + StatusTagM 的全部 import，
可逐条对照它们各自的出生批次：

| H5 页面 import 的模块 | 出生批次 |
| --- | --- |
| `api/job` `api/announcement` | 批次二 |
| `api/auth` `stores/user` `composables/useWebSocket` | 批次一 |
| `api/application` `api/resume` `utils/download` | 批次二/三 |
| `api/interview` `api/notification` `stores/notification` | 批次三 |
| `utils/format` `utils/request`（提示通道适配） | 批次一/二 |
| `constants`（`STATUS_THEME` / `DEMO_ACCOUNTS` / `HOME_BY_ROLE`） | 批次一/三 |

`src/api`、`src/stores`、`src/utils` 下**不存在任何 H5 专属文件**。
批次六只新增了 6 个 `.vue` 视图 + 1 个展示组件，以及共享层的 3 处小补丁
（`request.ts` 提示通道、`main.ts` Vant 函数式样式、`router`/`guards` 分流表）。
**"一套逻辑层、两套渲染层"是实测结论，不是架构口号。**

### 三个移动端专属设计点

1. **`van-list` 无限滚动 vs `el-pagination` 点击翻页**：交互范式随设备切换，
   但分页契约完全不变——两者都调 `jobsApi.list({ pageNum, pageSize })`，连 `pageSize=12` 都一样。
   实现要点：`finished` 用"已加载数 ≥ total"判定，比"本次返回为空"更可靠。
2. **请求层提示通道设备适配**：同一份错误码映射表，`isMobile()` 决定弹
   `ElMessage` 还是 Vant `showToast({type:'fail'})`——收敛在 `request.ts` 一处，页面零改动。
3. **H5 功能边界诚实叙事**：学生动线全覆盖；企业/管理端的重表格工作台**明确引导回 PC**，
   简历的结构化编辑也只在 PC 提供（小屏上多段表单是负体验）。边界即设计。

---

## 与开发文档的差异（均已按后端真实代码收敛）

> 完整核验结论见工作区 `API文档.md` 与后端源码；此处只记与本前端相关的关键点。

1. **业务码以 HTTP 400 返回**：后端 `GlobalExceptionHandler.mapHttpStatus()` 把
   1001/1002/1003/1004 映射为 HTTP 400。故 `request.ts` **优先采用响应体里的
   `data.code`**，否则用户永远看不到"今日投递已达上限"。
2. **时间格式是 ISO（带 `T`）**：`spring.jackson.date-format` 对 `LocalDateTime` 不生效。
3. **企业注册必须填企业名称**：`AuthService.register` 有硬校验。
4. **`/auth/refresh` 会将旧 Refresh Token 加入黑名单**：前端收到新凭证后须成对保存；JWT 使用随机 `jti` 保证同秒签发的新旧凭证不同。
5. **`GET /resumes/me` 不会自动建档**：投递链路、简历页、H5 投递均用
   `resumesApi.ensureExists()` 兜底。
6. **职位 keyword 不匹配企业名**：`JobService.pageApproved` 只 like 职位名/描述/要求/专业。
7. **`rating` 真实取值**：高度推荐 / 推荐 / 可以考虑 / 匹配度较低。
8. **邀约确认超时是 3 天而非 24 小时**（`TimeoutScanTask`）。
9. **面试状态文案以后端为准**：待确认邀约 / 已确认 / 通过 / 淘汰 / 已超时。
10. **没有"学生拒绝面试邀约"接口** → 界面只画"确认参加"。
11. **没有附件删除接口** → 删除只做视图移除并明确告知会复原。
12. **Offer 由终面 PASS 自动产生** → Offer 页只读。
13. **`/admin/users` 的 UserVO 字段不全**，且只按 username 模糊搜索。
14. **管理员密码是 123456**（`data.sql` 里 admin 的 BCrypt 密文与 student1 相同）。
15. **审核接口只有 PENDING 可决策**：非待审状态返回 1004。
16. **注册接口不会创建 resume 行**：新学生必须先 PUT 一次 `/resumes/me` 才能投递。

### 🔧 本项目的后端修复清单（前端开发中发现并修掉的真 bug）

| # | 位置 | 问题 | 影响 |
| --- | --- | --- | --- |
| 1 | `StatisticsService` 的 `@Cacheable` | 4 个**无参**方法共用 `statistics` 缓存名 → key 都是 `SimpleKey.EMPTY`，互相覆盖。实测先请求 `employment-rate-by-major` 缓存了 `ArrayList`，随后 `summaryCards()` 命中并强转 Map → `ClassCastException` → 接口 500 | **整个数据看板数字全为 0**；已加 `key = "#root.methodName"` |
| 2 | `WebMvcConfig` 静态映射 | `path.toUri().toString()` 产出的 file: URI 不带结尾斜杠，Spring 拼相对路径是直接字符串相接 → 实际指向 `.../uploadslicense/x.png` | **所有 `/uploads/**` 请求 404**；已补结尾斜杠 |
| 3 | `FileService.uploadLicense` | 沿用"仅 PDF"校验且落盘扩展名硬编码 `.pdf` | 营业执照传图片直接 400；与 §7.2「营业执照图片」矛盾。已允许 pdf/jpg/png/webp 并保留原扩展名（简历附件仍只允许 PDF） |
| 4 | `AiController`（批次1.5 实现） | `@ExceptionHandler` 写在 `@RestController` 内不生效；异步返回类型下异常不进 advice | 403/400/429 全变 500。已改为控制器内同步写响应（返回 null 让转换器跳过） |

### 相对文档的结构性优化

- **`layouts/AppShell.vue`**：三端布局 + 红点管道都收敛在这里。
- **门户与学生端共用 `PortalJobs.vue` / `JobDetail.vue`**：零重复代码。
- **`src/types/` 用 `.ts` 而非 `.d.ts`**。
- **`ChartCard.vue` + `useChart()`**：一图一卡片，各自持有实例、各自 dispose。
- **el-table 插槽 row 的 `asXxx()` 收窄**：每页一处定义，模板不写 `as any`。

---

## 验证工具

```bash
# 契约 / 后端
node scripts/smoke.mjs             # 后端契约冒烟（登录/刷新/错误码/分页）
node scripts/check-refresh.mjs     # 核验 refresh 是否轮换 token
node scripts/ai-smoke.mjs          # AI 网关：帧协议/角色边界/限流/热切换/跨端联动
node scripts/check-license.mjs     # 营业执照上传（图片/PDF/非法格式/静态访问）
node scripts/seed-notifications.mjs# 走真实企业流程生成通知与面试记录
node scripts/e2e-flow.mjs          # 🎤 三轮面试引擎全链路（自建学生+职位，可重复运行）

# 浏览器 E2E（需带调试端口的 Chrome）
node scripts/e2e.mjs               # 批次一：守卫/白名单/并发 401/设备分流
node scripts/e2e-batch2.mjs        # 批次二：门户三页/登录/主题色/角色 CTA
node scripts/e2e-batch3.mjs        # 批次三：学生端 7 页 + AI 诊断打字机
node scripts/e2e-batch4.mjs        # 批次四：企业端 6 页 + AI 生成 JD 双标记
node scripts/e2e-batch5.mjs        # 批次五：管理端 5 页 + 五图看板 + AI 热切换
node scripts/e2e-batch6.mjs        # 批次六：H5 六页 + van-list + 双向设备分流
node scripts/e2e-ai.mjs            # 浏览器内真实 aiStream 流式/中止/错误体识别
node scripts/e2e-ws.mjs            # WS 推送 → 红点实时（不刷新页面）
```

启动浏览器：`chrome --headless=new --remote-debugging-port=9333 --user-data-dir=.chrome-probe about:blank`

> ⚠️ 脚本编写注意（都是踩过的坑）：
> ① 浏览器 profile **跨脚本复用**，测"未登录/游客"场景前必须先清 localStorage；
>    测登录页也要清——`Login.vue` 发现已登录会直接跳工作台，表单根本不渲染；
> ② 不要在 `Runtime.evaluate` 里 `import('/src/...')`——Vite dev 的依赖优化
>    可能触发整页 reload，导致该次求值**永久挂起**；改为走真实用户路径；
> ③ 每次导航后等 `document.readyState === 'complete'`，**并且**用
>    `waitFor(selector)` 等关键元素出现再断言——Vite 首次编译有秒级延迟；
> ④ **不要在同一脚本里反复调 `login`**：登录接口有"每 IP 每分钟 10 次"限流
>    （`RateLimitInterceptor`），反复登录会 429 并因 `j.data` 为 null 抛 TypeError。
>    集中登录一次、复用 token；
> ⑤ 跨角色全链路测试必须**能自造数据**（自建学生 + 职位 + 管理员审核 + 建档），
>    否则受"每日 10 投/7 天冷却/同职位去重/无简历不能投"限制，跑几轮必然失败；
> ⑥ `van-list` 的首次加载由"列表进入视口"触发，DOM 快照时可能还是 0 张——
>    先滚到列表处再断言。

---

## 目录结构

```
src/
├── api/            auth · ai(SSE) · job · announcement · application · resume
│                   · interview · notification · company · admin
├── assets/styles/  variables.scss（Token）· element-theme.scss（EP 主题）· index.scss
├── components/     JobCard.vue · StatusTag.vue · ScoreRing.vue · ChartCard.vue
│                   └── mobile/StatusTagM.vue
├── composables/    useWebSocket.ts · useChart.ts（ECharts 按需 + RO + 主题同源）
├── constants.ts    HOME_BY_ROLE · STATUS_THEME · DEMO_ACCOUNTS · APPLICATION_STATUS_OPTIONS
├── layouts/        AppShell + 三端布局 + PortalLayout + MobileLayout
├── router/         index.ts（26 条路由）· guards.ts（三段式守卫）
├── stores/         user.ts · notification.ts
├── types/          api.ts（契约类型）· router.d.ts（meta 增强）
├── utils/          request.ts（刷新队列 + 提示通道设备适配）· device.ts
│                   · format.ts · download.ts（鉴权下载）
└── views/
    ├── pc/         Home · PortalJobs · JobDetail · Login
    ├── pc/student/      Dashboard · ResumeManage · MatchCenter · MyApplications · NotificationCenter
    ├── pc/enterprise/   Dashboard · JobManage · JobEdit · Candidates · InterviewManage · OfferMonitor
    ├── pc/admin/        Dashboard · CompanyAudit · JobAudit · UserManage · Settings
    └── mobile/          Home · Jobs · JobDetail · Login · Profile · ResumePreview
```
