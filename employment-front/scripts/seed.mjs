/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 种子数据脚本（直插 MySQL）—— 批次七
 * ============================================
 * 🎤 答辩可讲（四个设计点）：
 *
 * 1.【为什么直插 SQL 而不走 API】
 *    ① 投递 createTime 回填：只有直插才能把 330 条投递铺在 30 天时间轴上，
 *       管理端「近 7 天投递趋势」才有真实起伏（走 API 全是"今天"一条直线）；
 *    ② 绕开业务约束：每日 10 投、撤回后 7 天冷却、24h 邀约超时是"运行时规则"，
 *       直插合法绕过——这些规则保护的是业务一致性，而种子数据本身就是测试数据；
 *    ③ 速度：330 投递 + 约 700 通知，走 API 要处理 JWT/限流，SQL 秒级完成。
 *
 * 2.【schema 自适应】insertRows() 先 SHOW COLUMNS 再按"列名交集"插入——
 *    文档字段名与后端真实 DDL 漂移时（多一列/少一列/命名差异）脚本不崩，
 *    只要求"同名子集"存在。零维护成本的防御式设计。
 *
 * 3.【幂等且保留原演示账号】先删除 id > 内置基线 的业务行，再重灌。
 *    admin/student1/company1/company2 四个账号（data.sql 预置）原样保留，
 *    且 student1 / company1 / company2 的业务数据也被重建为"有故事线"的完整样例，
 *    因此**演示脚本与 E2E 测试在重灌后依然全部可用**。
 *
 * 4.【可复现随机】mulberry32 固定种子——重跑数据完全一致，
 *    演示彩排所见即答辩所得（不会"昨天看板好好的今天变了"）。
 *
 * ⚠️ 会清空并重灌业务表（保留四个内置账号与公告之外的一切都会被重建）！
 *    运行前请自行备份：
 *      mysqldump -u root -p --databases employment_platform > backup.sql
 *    仅限隔离的演示库，确认备份后设置 CONFIRM_RESET_DEMO_DATA=yes 再运行 npm run seed
 *    环境变量：DB_HOST / DB_PORT / DB_USER / DB_PASSWORD / DB_NAME
 */
import mysql from 'mysql2/promise'
import { requireDbPassword } from './lib/local-db.mjs'

/* ══════════════ 配置 ══════════════ */
if (process.env.CONFIRM_RESET_DEMO_DATA !== 'yes') {
  throw new Error('此操作会清除并重建业务数据。请先确认目标为隔离的演示库，再设置 CONFIRM_RESET_DEMO_DATA=yes。')
}
const DB = {
  host: process.env.DB_HOST ?? 'localhost',
  port: Number(process.env.DB_PORT ?? 3306),
  user: process.env.DB_USER ?? 'root',
  password: requireDbPassword(),
  database: process.env.DB_NAME ?? 'employment_platform',
}

/**
 * ⚠️ 内置账号基线：id <= 4 的 sys_user 与对应资料**不删除**。
 *    data.sql 里这四个密码密文相同（均为 123456），
 *    文档写的 admin/admin123 是错的，这里沿用以保证演示账号行为一致。
 */
const BUILTIN_PASSWORD_HASH = '$2a$10$JqQUYNyV.vZ1z6PSzv2w9O5nekXgaLs1vDpsEbMjsaob675CazBm2'

const COUNTS = { students: 52, companies: 18, jobs: 112, applications: 330 }
const DAY = 86400000

/* ══════════════ 可复现随机 ══════════════ */
function mulberry32(seed) {
  return () => {
    seed |= 0
    seed = (seed + 0x6d2b79f5) | 0
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}
const rnd = mulberry32(20260923)
const pick = (arr) => arr[Math.floor(rnd() * arr.length)]
const int = (min, max) => min + Math.floor(rnd() * (max - min + 1))
/** 按权重挑选（权重数组与候选数组等长） */
function weighted(options, weights) {
  const total = weights.reduce((a, b) => a + b, 0)
  let r = rnd() * total
  for (let i = 0; i < options.length; i++) {
    r -= weights[i]
    if (r < 0) return options[i]
  }
  return options[options.length - 1]
}

/* ══════════════ 时间工具 ══════════════ */
const pad = (n) => String(n).padStart(2, '0')
const fmt = (d) =>
  `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ` +
  `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`

/** daysAgo 天前的某个时刻 */
const at = (daysAgo, hour = 10, minute = 0) => {
  const d = new Date(Date.now() - daysAgo * DAY)
  d.setHours(hour, minute, int(0, 59), 0)
  return fmt(d)
}

/**
 * ⚠️ 投递时间必须**晚于**职位发布时间（踩过：330 条里有 183 条违反，占 56%）。
 *
 * 根因：`job.create_time` 与 `application.create_time` 的 daysAgo 各自独立随机取，
 * 于是出现"职位还没发布，学生就投了"这种逻辑上不可能的数据。
 * 它直接污染了「投递时机 vs 已读率」洞察——该分析只统计
 * `0 <= 投递时间 - 发布时间` 的记录，导致样本从 330 掉到 179。
 *
 * 为什么用**重采样**而不是直接夹取（`min(appDaysAgo, jobDaysAgo - 1)`）：
 *   夹取会把所有"投得太早"的投递**全部压到 jobDaysAgo - 1 这一天**，
 *   在该日制造一个人为尖峰，同时让其余日子被抽空——
 *   这比原来的错误更难发现，因为总量看起来正常。
 *   重采样保留了原有的时间分布形状（`weightedDaysAgo` 的近 7 天权重仍然生效），
 *   只是把不可能的样本剔除后重新抽取。
 *
 * @param jobDaysAgo 职位的 daysAgo（越小越新）
 * @returns 合法的投递 daysAgo：严格小于 jobDaysAgo（即时间上更晚）
 */
function applicationDaysAgo(jobDaysAgo) {
  // 职位当天发布、当天不可能被投——至少留出 1 天，否则时序校验会出现"同一时刻"
  const upper = jobDaysAgo - 1
  if (upper <= 0) {
    return 0
  }
  for (let i = 0; i < 30; i++) {
    const d = weightedDaysAgo()
    if (d <= upper) {
      return d
    }
  }
  // 30 次都没抽中（职位很新时概率不低）：直接取上界，此时分布已无所谓，
  // 保证"合法"优先于"分布形状"
  return upper
}

/**
 * ⚠️⚠️ 时序正确性的**唯一正确写法**（这里踩过大坑，改动前务必读完）
 *
 * `daysAgo` 的语义是"**多少天前**"——所以时间上更**晚**发生的事件，
 * daysAgo 反而更**小**。要把一个后续事件排在主事件之后 delta 天，必须用
 * `after(mainDaysAgo, delta) = mainDaysAgo - delta`。
 *
 * 早期代码到处写成 `Math.max(0, daysAgo - 1)` 并当作"晚一天"用，方向正好相反，
 * 结果"企业查看简历"被排到了"学生投递"**之前**。实测全库有 **106 处**时间倒挂，
 * 直接让"投递→已读耗时"算出 -7 小时这种不可能的值。
 *
 * 另外 `Math.max(0, …)` 还有一个**容易被忽略但必须保留**的作用：
 * 它把结果夹在"不早于今天"，避免 age 很小的投递被推到**未来**。
 * 但这也意味着：当 delta 大于 age 时偏移会被压缩到 0，
 * 此时**必须**换用更小的 delta，否则会退化成"投递与查看同一时刻"而丢失间隔信息。
 *   更好的做法是用下面的 {@link afterAt} 显式给出小时。
 */
const after = (daysAgo, delta) => Math.max(0, daysAgo - delta)

/**
 * `after()` 的进阶版：**同时指定小时**。
 *
 * 为什么必须多这一个函数（实测踩坑）：
 *   `after()` 里有 `Math.max(0, …)` 夹取。当投递很"年轻"（daysAgo 很小）时，
 *   连 delta 都会被压到 0 —— 于是"投递/查看/邀约"等事件**全落在同一天**。
 *   此时决定先后顺序的**只剩小时**，而早期小时是 `int(9,20)` 随机取的，
 *   顺序完全由抖动决定 → 实测仍有 58 处状态日志倒挂。
 *
 *   解决办法：给每个语义化事件一个**固定且递增的小时**，
 *   这样"同日"时按小时有序，"跨日"时按天数有序，两种情况都成立。
 *   本文件统一使用 EVENT_HOUR 语义表，新增事件时从表里取，不要写字面量小时。
 */
const afterAt = (daysAgo, delta, hour, minute = 0) => at(after(daysAgo, delta), hour, minute)

/**
 * 事件语义小时表 —— **数值即先后顺序**（同日时靠它保证时序）。
 * 跨日时天数起主导作用，所以这里的值只要求同日内单调。
 */
const EVENT_HOUR = {
  APPLY: 9, // 学生投递
  VIEW: 10, // 企业查看
  NOTIFY: 11, // 各类通知
  WITHDRAW: 12, // 学生撤回
  EXPIRE: 13, // 系统超时
  REJECT: 14, // 简历筛选淘汰
  INVITE: 15, // 面试邀约
  CONFIRM: 16, // 学生确认
  INTERVIEW: 17, // 面试进行
  FEEDBACK: 18, // 面试反馈
  OFFER: 19, // 发放 Offer
  HIRE: 20, // 接受 Offer
}

/**
 * 加权随机"几天前"——近 7 天权重刻意抬高，
 * 让管理端「近 7 天投递趋势」有肉眼可见的起伏而不是一条平线。
 */
const DAY_WEIGHTS = [9, 31, 16, 26, 6, 22, 14, 5, 7, 4, 6, 3, 5, 4, 3, 4, 2, 3, 3, 2, 2, 3, 2, 1, 2, 2, 1, 1, 2, 1]
function weightedDaysAgo() {
  const total = DAY_WEIGHTS.reduce((a, b) => a + b, 0)
  let r = rnd() * total
  for (let i = 0; i < DAY_WEIGHTS.length; i++) {
    r -= DAY_WEIGHTS[i]
    if (r < 0) return i
  }
  return 0
}

/* ══════════════ 基础数据池 ══════════════ */
const TECH_MAJORS = [
  '计算机科学与技术',
  '软件工程',
  '数据科学与大数据技术',
  '信息安全',
  '物联网工程',
  '电子信息工程',
]
const BIZ_MAJORS = ['工商管理', '会计学', '市场营销', '英语']
const ALL_MAJORS = [...TECH_MAJORS, ...BIZ_MAJORS, '自动化', '通信工程']
const EDUCATIONS = ['本科', '本科', '本科', '硕士', '专科']

const SKILL_POOL = {
  后端: ['Java', 'Spring Boot', 'MySQL', 'Redis', 'MyBatis', 'RabbitMQ', 'Linux'],
  前端: ['Vue', 'React', 'TypeScript', 'JavaScript', 'HTML/CSS', 'Webpack', '小程序'],
  数据: ['Python', 'SQL', 'Spark', 'Hadoop', 'Pandas', '机器学习', 'Excel'],
  测试: ['自动化测试', 'Selenium', 'JMeter', 'Postman', 'Python', 'Linux'],
  产品: ['需求分析', 'Axure', '用户调研', '数据分析', '竞品分析'],
  运营: ['新媒体运营', '文案策划', '短视频剪辑', '活动策划', '数据分析'],
  财会: ['初级会计', 'Excel', '用友', '审计基础', '税务'],
  外语: ['英语六级', '商务英语', '翻译', '跨境沟通'],
}

const COMPANY_POOL = [
  ['星辰科技', '互联网', '后端'],
  ['云启网络', '互联网', '前端'],
  ['数联智能', '人工智能', '数据'],
  ['恒信软件', '企业服务', '后端'],
  ['光年信息', '互联网', '测试'],
  ['锐驰科技', '智能制造', '后端'],
  ['鲸落数据', '大数据', '数据'],
  ['南风网络', '电商', '前端'],
  ['方舟云', '云计算', '后端'],
  ['清源信息', '信息安全', '后端'],
  ['禾木传媒', '文化传媒', '运营'],
  ['锦程教育', '教育培训', '产品'],
  ['华信会计', '财务咨询', '财会'],
  ['远洋贸易', '国际贸易', '外语'],
  ['联创电子', '电子信息', '测试'],
  ['天成智造', '智能制造', '产品'],
  ['海纳数据', '大数据', '数据'],
  ['知远网络', '互联网', '前端'],
]

/** 职位模板：名称 / 大类 / 薪资区间 / 描述要点 / 要求要点 */
const JOB_TEMPLATES = [
  ['Java 后端开发工程师', '后端', ['12k-20k', '15k-25k', '10k-18k']],
  ['前端开发工程师', '前端', ['11k-18k', '13k-22k', '9k-15k']],
  ['数据分析师', '数据', ['12k-20k', '10k-16k', '14k-24k']],
  ['软件测试工程师', '测试', ['9k-14k', '8k-13k', '10k-16k']],
  ['产品经理', '产品', ['13k-22k', '15k-25k', '11k-19k']],
  ['新媒体运营专员', '运营', ['7k-11k', '8k-12k', '6k-10k']],
  ['会计', '财会', ['7k-12k', '8k-13k', '6k-10k']],
  ['跨境电商运营', '外语', ['8k-14k', '9k-15k', '7k-12k']],
  ['算法工程师', '数据', ['18k-30k', '20k-35k', '16k-28k']],
  ['运维开发工程师', '后端', ['12k-19k', '11k-17k', '13k-21k']],
]

const DESCRIPTIONS = {
  后端: [
    '负责公司核心业务系统的后端开发与迭代维护，保障服务高可用与高性能。',
    '参与需求评审与技术方案设计，独立完成模块开发、联调与上线。',
    '参与系统性能优化与线上问题排查，持续提升代码质量与研发效率。',
  ],
  前端: [
    '负责 Web 前端页面开发与交互实现，保障多端一致的体验。',
    '参与组件库与前端工程化建设，提升团队开发效率。',
    '与产品、设计、后端协作完成需求交付，持续优化页面性能。',
  ],
  数据: [
    '负责业务数据指标体系搭建与数据分析，输出可落地的结论。',
    '参与数据仓库与 ETL 流程建设，保障数据准确与及时。',
    '通过数据挖掘与建模支持业务决策，推动数据驱动文化落地。',
  ],
  测试: [
    '负责功能测试、接口测试与自动化脚本编写，保障交付质量。',
    '参与测试方案设计、用例评审与缺陷跟踪闭环。',
    '推动测试流程与工具建设，提升整体回归效率。',
  ],
  产品: [
    '负责产品需求调研、原型设计与需求文档撰写。',
    '协调设计、研发与测试推进项目落地，把控交付节奏。',
    '跟踪上线数据与用户反馈，持续迭代产品方案。',
  ],
  运营: [
    '负责新媒体内容策划与账号运营，提升品牌曝光与用户增长。',
    '策划并执行线上活动，跟踪活动数据并输出复盘报告。',
    '参与用户社群维护与用户调研，沉淀运营方法论。',
  ],
  财会: [
    '负责日常账务处理、凭证编制与报表出具。',
    '参与成本核算与预算跟踪，协助完成税务申报。',
    '配合内外部审计，保障财务数据合规准确。',
  ],
  外语: [
    '负责海外平台店铺运营与客户沟通，维护店铺评分与销量。',
    '跟进跨境物流与售后问题，优化履约体验。',
    '参与海外市场调研与选品，协助制定推广方案。',
  ],
}

const REQUIREMENTS = {
  后端: [
    '1. 熟悉 Java 与 Spring Boot，理解常用设计模式；',
    '2. 掌握 MySQL 索引优化与 Redis 缓存使用；',
    '3. 具备良好的编码习惯与团队协作意识。',
  ],
  前端: [
    '1. 熟悉 Vue3 或 React，掌握 HTML/CSS/JavaScript 基础；',
    '2. 了解前端工程化工具（Vite / Webpack）；',
    '3. 有组件库或性能优化经验者优先。',
  ],
  数据: [
    '1. 熟练使用 SQL，掌握 Python 数据分析库；',
    '2. 了解数据仓库与常见统计分析方法；',
    '3. 有可视化或建模经验者优先。',
  ],
  测试: [
    '1. 熟悉测试流程与用例设计方法；',
    '2. 了解 JMeter / Postman 等接口测试工具；',
    '3. 细心负责，具备较强的沟通能力。',
  ],
  产品: [
    '1. 具备良好的沟通表达与文档撰写能力；',
    '2. 熟悉 Axure / Figma 等原型工具；',
    '3. 有校园项目或实习产品经验者优先。',
  ],
  运营: [
    '1. 熟悉主流新媒体平台玩法，文案能力佳；',
    '2. 具备数据敏感度，能用数据复盘活动效果；',
    '3. 有账号运营或活动策划经验者优先。',
  ],
  财会: [
    '1. 财务、会计相关专业，了解会计准则；',
    '2. 熟练使用 Excel 与用友等财务软件；',
    '3. 细致耐心，具备良好的职业操守。',
  ],
  外语: [
    '1. 英语听说读写流利，CET-6 及以上优先；',
    '2. 了解跨境电商平台规则与运营流程；',
    '3. 具备较强的学习能力与抗压能力。',
  ],
}

const SURNAMES = '赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严华金魏陶姜'
const GIVEN_NAMES = ['伟', '芳', '娜', '敏', '静', '磊', '洋', '强', '杰', '涛', '明', '超', '晨', '欣', '雨', '子涵', '思远', '嘉怡', '浩然', '梓萱']

const NOTICE_TEMPLATES = {
  applied: (job) => `学生投递了职位《${job}》，请及时查看简历`,
  viewed: (job) => `企业已查看您对职位《${job}》的投递`,
  invited: (round, job) => `您收到《${job}》的${round}邀约，请在 3 天内确认`,
  confirmed: (round, job) => `学生已确认参加《${job}》的${round}`,
  passed: (round, job) => `恭喜！您已通过《${job}》的${round}`,
  failed: (round, job) => `很遗憾，您未通过《${job}》的${round}`,
  offer: (job) => `恭喜！企业就《${job}》向您发出录用 Offer，请在 3 天内确认`,
  hired: (job) => `学生已接受《${job}》的 Offer，请安排入职事宜`,
  rejectedByStudent: (job) => `学生拒绝了你对《${job}》发出的 Offer`,
  companyAudited: (name) => `您的企业资质已通过审核，可以发布职位了`,
  jobAudited: (job) => `您发布的职位《${job}》已通过审核`,
}

/* ══════════════ 连接与工具 ══════════════ */
const conn = await mysql.createConnection({
  host: DB.host,
  port: DB.port,
  user: DB.user,
  password: DB.password,
  database: DB.database,
  multipleStatements: true,
})

console.log(`已连接 ${DB.user}@${DB.host}:${DB.port}/${DB.database}\n`)

/** 读取表列名（schema 自适应的基础） */
async function columnsOf(table) {
  const [rows] = await conn.query(`SHOW COLUMNS FROM \`${table}\``)
  return new Set(rows.map((r) => r.Field))
}

/**
 * 🎤 schema 自适应插入：只插入"我提供的字段"与"表实际存在的列"的交集。
 *    表里多出来的列用默认值，我提供但表里没有的字段自动忽略——字段漂移不致命。
 */
function makeInserter(table, actualCols) {
  return async function insertRows(rows) {
    if (!rows.length) return 0
    const provided = Object.keys(rows[0]).filter((k) => actualCols.has(k))
    const skipped = Object.keys(rows[0]).filter((k) => !actualCols.has(k))
    if (skipped.length) {
      console.warn(`   ⚠️ ${table} 忽略不存在的列：${skipped.join(', ')}`)
    }
    const sql = `INSERT INTO \`${table}\` (${provided.map((c) => `\`${c}\``).join(',')}) VALUES ?`
    const values = rows.map((r) => provided.map((c) => (r[c] === undefined ? null : r[c])))
    await conn.query(sql, [values])
    return rows.length
  }
}

/** 清空某表并重置自增（保留 id <= keepBelow 的行） */
async function clearTable(table, keepBelow = 0) {
  if (keepBelow > 0) {
    await conn.query(`DELETE FROM \`${table}\` WHERE id > ?`, [keepBelow])
    const [[{ maxId }]] = await conn.query(`SELECT COALESCE(MAX(id), 0) AS maxId FROM \`${table}\``)
    await conn.query(`ALTER TABLE \`${table}\` AUTO_INCREMENT = ${Number(maxId) + 1}`)
  } else {
    await conn.query(`TRUNCATE TABLE \`${table}\``)
  }
}

/* ══════════════ 1. 清理（只保留 4 个内置 sys_user 登录行） ══════════════ */
console.log('【1/9】清理旧业务数据（保留 admin/student1/company1/company2 的登录账号）…')
/**
 * 🎤 只保留 sys_user 里 id<=4 的**登录行**，其余业务行全部重建。
 *
 * ⚠️ 一开始想"保留 student1/company1/company2 的业务资料行"，结果必然主键冲突——
 *    因为脚本随后又要用显式 id 重建这三条（好让演示数据有完整故事线）。
 *    正解是：**登录凭据（sys_user）沿用内置，业务资料（student/company/...）一律重建**，
 *    这样既保住了四个演示账号的密码与角色，又避免"保留 + 重建"撞主键。
 *    另外 student/company 对 sys_user 是 ON DELETE CASCADE，
 *    删 sys_user 也会级联清掉旧资料行，与显式清表互为保险。
 */
await clearTable('sys_user', 4) // 只删 id > 4 的账号，admin(1)/student1(2)/company1(3)/company2(4) 保留
await clearTable('application_status_log')
await clearTable('notification')
await clearTable('interview_record')
await clearTable('application')
await clearTable('resume_attachment')
await clearTable('resume')
await clearTable('job')
await clearTable('company') // company1/company2 的资料行由脚本用显式 id 重建
await clearTable('student') // student1 的资料行由脚本用显式 id 重建
console.log('   完成\n')

/* ══════════════ 2. 学生（52 个，student1 为首位） ══════════════ */
console.log('【2/9】生成学生与简历…')
const students = [
  // id=1 就是内置的 student1（user_id=2，张三），补上完整资料与简历
  { id: 1, userId: 2, realName: '张三', major: '计算机科学与技术', graduationYear: 2026, education: '本科' },
]
const newUsers = []
let userIdCursor = 100 // 从 100 开始，避开内置的 1~4 与历史账号
for (let i = 0; i < COUNTS.students - 1; i++) {
  const major = pick(ALL_MAJORS)
  const realName = SURNAMES[int(0, SURNAMES.length - 1)] + pick(GIVEN_NAMES)
  const userId = userIdCursor++
  const username = `student${i + 2}`
  newUsers.push({ id: userId, username, password: BUILTIN_PASSWORD_HASH, role_key: 'STUDENT', status: 1, create_time: at(int(30, 200), 9) })
  students.push({ id: i + 2, userId, realName, major, graduationYear: int(2025, 2027), education: pick(EDUCATIONS) })
}

const skillOf = (student) => {
  const major = student.major
  if (major.includes('计算机') || major.includes('软件') || major.includes('信息')) return pick([...SKILL_POOL.后端, ...SKILL_POOL.前端])
  if (major.includes('数据')) return SKILL_POOL.数据
  if (major.includes('电子') || major.includes('通信') || major.includes('自动化')) return [...SKILL_POOL.测试.slice(0, 3), 'Linux']
  if (major.includes('会计') || major.includes('工商') || major.includes('市场营销')) return SKILL_POOL.财会
  if (major.includes('英语')) return SKILL_POOL.外语
  return SKILL_POOL.运营
}

const resumes = []
const studentSkillMap = new Map()
students.forEach((s, idx) => {
  // 每位学生 3~6 个技能标签
  const pool = skillOf(s)
  const count = int(3, 6)
  const skills = []
  for (let i = 0; i < count; i++) {
    const sk = pick(pool)
    if (!skills.includes(sk)) skills.push(sk)
  }
  studentSkillMap.set(s.id, skills)

  const education = [
    {
      school: pick(['XX大学', '某某理工大学', '南方科技大学', '江城大学', '海滨学院']),
      major: s.major,
      degree: s.education,
      startDate: `${s.graduationYear - 4}-09`,
      endDate: `${s.graduationYear}-06`,
    },
  ]
  const projects = [
    {
      name: pick(['校园二手交易平台', '在线考试系统', '图书管理系统', '数据可视化大屏', '智能客服问答机器人', '电商后台管理系统']),
      role: pick(['后端开发', '前端开发', '全栈开发', '核心成员']),
      description: pick([
        '基于 Spring Boot 实现商品发布、订单与站内信模块，接口平均响应由 300ms 优化至 80ms。',
        '使用 Vue3 + TypeScript 完成前端开发，抽取 12 个公共组件，页面首屏加载缩短 40%。',
        '负责数据清洗与指标计算，用 Pandas 处理 50 万条记录，输出周报自动化脚本。',
        '参与需求分析与原型设计，推动 3 个迭代按期交付，用户满意度提升至 92%。',
      ]),
    },
  ]
  resumes.push({
    id: idx + 1,
    student_id: s.id,
    title: '默认简历',
    is_default: 1,
    education_json: JSON.stringify(education),
    project_json: JSON.stringify(projects),
    skill_json: JSON.stringify(skills),
    create_time: at(40, 15),
    update_time: at(int(1, 25), 15),
  })
})

/**
 * student1 的第二份简历，用来演示“改完之后有没有更好”。
 * 已读率差异由下面的投递抽样决定，不在这里写死百分比。
 */
const revisedResumeId = resumes.length + 1
resumes.push({
  id: revisedResumeId,
  student_id: students[0].id,
  title: '秋招修订版',
  is_default: 0,
  education_json: resumes[0].education_json,
  project_json: resumes[0].project_json,
  skill_json: JSON.stringify([...studentSkillMap.get(students[0].id), 'Spring Boot']),
  create_time: at(18, 15),
  update_time: at(10, 15),
})

console.log(`   学生 ${students.length} 个 · 简历 ${resumes.length} 份`)
console.log('   完成\n')

/* ══════════════ 3. 企业（18 个，company1/2 为首两位） ══════════════ */
console.log('【3/9】生成企业与账号…')
const companies = [
  // id=1 是内置 company1（user_id=3，杭州云启科技有限公司），id=2 是 company2（user_id=4，上海星辉网络有限公司）
  { id: 1, userId: 3, companyName: '杭州云启科技有限公司', auditStatus: 'APPROVED', category: '互联网', track: '后端' },
  { id: 2, userId: 4, companyName: '上海星辉网络有限公司', auditStatus: 'APPROVED', category: '互联网', track: '数据' },
]
const companyUsers = []
// 还要生成 16 家（company1/company2 是内置的，已占 2 个名额）
for (let i = 0; i < COUNTS.companies - 2; i++) {
  const [name, category, track] = COMPANY_POOL[i % COMPANY_POOL.length]
  const userId = userIdCursor++
  const suffix = i < COMPANY_POOL.length ? '' : `（${i + 1}）`
  /**
   * 审核三态分布：**14 已通过 / 2 待审核 / 2 已驳回**
   *
   * ⚠️ 这里踩过一个 off-by-one：写成 `i < 16 ? 'PENDING' : 'REJECTED'`
   *    时 i 只到 15，"已驳回"分支**永远不会命中**，导致：
   *    ① 管理端「企业审核 → 已驳回」Tab 恒为空；
   *    ② 批次七回归清单 C19「被驳回企业 红横幅 + 重提」这条演示动线**无法演示**。
   *    14 + 2 + 2 = 18 家，且 company18（i=15）就是被驳回的那家。
   */
  const auditStatus = i < 12 ? 'APPROVED' : i < 14 ? 'PENDING' : 'REJECTED'
  companyUsers.push({
    id: userId,
    // 账号命名与文档一致：company3 ~ company18（company1/company2 是内置账号）
    username: `company${i + 3}`,
    password: BUILTIN_PASSWORD_HASH,
    role_key: 'COMPANY',
    status: 1,
    create_time: at(int(20, 180), 10),
  })
  companies.push({
    id: i + 3,
    userId,
    companyName: `${name}有限公司${suffix}`,
    auditStatus,
    category,
    track,
    rejectReason: auditStatus === 'REJECTED' ? '营业执照图片模糊，无法核验经营范围，请重新上传' : null,
  })
}
console.log(`   企业 ${companies.length} 家（已通过 ${companies.filter((c) => c.auditStatus === 'APPROVED').length} / 待审核 ${companies.filter((c) => c.auditStatus === 'PENDING').length} / 已驳回 ${companies.filter((c) => c.auditStatus === 'REJECTED').length}）`)
console.log('   完成\n')

/* ══════════════ 4. 职位（112 个） ══════════════ */
console.log('【4/9】生成职位…')
const jobs = []
let jobId = 1
/** 已通过的企业才能挂职位；待审核/被驳回企业不产生职位（避免脏数据） */
const approvedCompanies = companies.filter((c) => c.auditStatus === 'APPROVED')

while (jobs.length < COUNTS.jobs) {
  const company = approvedCompanies[jobs.length % approvedCompanies.length]
  const [title, track, salaries] = JOB_TEMPLATES[int(0, JOB_TEMPLATES.length - 1)]
  // 职位审核状态分布：约 88% 通过、8% 待审核、4% 驳回
  const auditStatus = weighted(['APPROVED', 'PENDING', 'REJECTED'], [88, 8, 4])
  const daysAgo = weightedDaysAgo()

  jobs.push({
    id: jobId++,
    company_id: company.id,
    title,
    description: DESCRIPTIONS[track].join('\n'),
    requirement: REQUIREMENTS[track].join('\n'),
    salary: pick(salaries),
    // 专业要求：技术岗限定对口专业，非技术岗写"不限"
    major: ['产品', '运营', '财会', '外语'].includes(track) ? '不限' : pick(TECH_MAJORS),
    audit_status: auditStatus,
    reject_reason: auditStatus === 'REJECTED' ? pick(['职位描述过于简单，缺少具体岗位职责', '薪资范围填写不规范']) : null,
    version: 0,
    /**
     * ⚠️ 小时必须**早于** EVENT_HOUR.APPLY（投递小时），不能随机到 9~18。
     *
     * 踩过的坑：当投递与职位发布落在**同一天**（daysAgo 都是 0）时，
     * 唯一的先后依据就是小时/秒。早期职位小时随机取 9~18、投递固定 9 点，
     * 于是出现「职位 09:00:40 发布、投递 09:00:23」这类**秒级倒挂**，
     * 自检报"投递不早于职位发布：异常 8 条"，且因为只差几十秒极难察觉。
     * 固定为 APPLY - 1 小时，保证同日时"发布在前"始终成立。
     */
    create_time: at(daysAgo, EVENT_HOUR.APPLY - 1),
    update_time: at(daysAgo, EVENT_HOUR.APPLY - 1),
    /**
     * ⚠️ 非 DB 字段，仅供生成投递时约束时序用（不会被插入，insert 是按表结构取字段的）。
     *    投递必须晚于职位发布，而判断依据就是职位的 daysAgo。
     */
    _daysAgo: daysAgo,
  })
}
const approvedJobs = jobs.filter((j) => j.audit_status === 'APPROVED')
console.log(`   职位 ${jobs.length} 个（已通过 ${approvedJobs.length} / 待审核 ${jobs.filter((j) => j.audit_status === 'PENDING').length} / 已驳回 ${jobs.filter((j) => j.audit_status === 'REJECTED').length}）`)
console.log('   完成\n')

/* ══════════════ 5. 投递 + 面试 + 通知 + 状态日志（330 条） ══════════════ */
console.log('【5/9】生成投递及其关联的面试记录 / 通知 / 状态日志…')

const applications = []
const interviews = []
const notifications = []
const statusLogs = []
let appId = 1
let interviewId = 1
/**
 * 去重键：后端会把 (studentId, jobId) 视为"同一职位不可重复投递"，
 * 种子数据必须同样保持唯一，否则前端/后端读到重复会显得不真实。
 */
const usedPairs = new Set()

/**
 * 阶段 0.6：已读概率按投递时机建模（演示构造，不是真实招聘数据）。
 *
 * 早期“是否被查看”由 STATUS_WEIGHTS 纯随机决定，与投递早晚无关。
 * 修完“投递早于职位发布”后，时机桶已读率变成平线，甚至 4-7 天最高，
 * 后端再按最高桶生成“越晚投越容易没人看”就会讲出相反的故事。
 *
 * 这里只让“会不会被查看”依赖距发布天数；查看之后的面试/Offer/淘汰
 * 仍走原来的状态机分支。WITHDRAWN / 未查看超时发生在查看之前，不进已读分子。
 */
function viewProbability(daysAfterPost) {
  if (daysAfterPost <= 3) return 0.72
  if (daysAfterPost <= 7) return 0.55
  return 0.38
}

/**
 * 与“是否被查看”联合采样，避免状态和查看日志各抽各的。
 * 已读之后的权重保持原来 VIEWED 及之后的相对比例，只是整体被时机概率缩放。
 */
function sampleApplicationOutcome(daysAfterPost, bias = 0) {
  const viewed = rnd() < Math.min(0.92, Math.max(0.08, viewProbability(daysAfterPost) + bias))
  if (!viewed) {
    return weighted(['SUBMITTED', 'WITHDRAWN', 'EXPIRED'], [22, 10, 6])
  }
  return weighted(
    ['VIEWED', 'INTERVIEWING', 'OFFER_PENDING', 'HIRED', 'REJECTED'],
    [16, 12, 4, 10, 20],
  )
}

/**
 * 写一条通知。
 *
 * ⚠️ 小时**不再随机**：早期用 `int(9,20)`，当多个事件因 `after()` 夹取而落在
 *    同一天时，先后顺序完全由这个随机小时决定 → 产生时间倒挂。
 *    现在统一按事件语义给固定小时（EVENT_HOUR），同日时天然有序。
 */
function pushNotification(userId, content, daysAgo, hour = EVENT_HOUR.NOTIFY) {
  notifications.push({
    user_id: userId,
    content,
    // 约 45% 未读——保证红点有数字可看，且通知中心"仅看未读"有内容
    is_read: rnd() < 0.45 ? 0 : 1,
    create_time: at(daysAgo, hour),
  })
}

/**
 * 写一条状态流转日志。
 *
 * @param exactTime 可选。**显式指定精确时刻**，用于"必须与某个已有时刻完全一致"的场景。
 *   典型用途：投递的起点日志（from=null→SUBMITTED）必须与 `application.create_time`
 *   **完全相同**。否则 `at()` 内部的随机秒会让两者相差几秒，
 *   顺序取决于抖动 → 出现"状态日志早于投递本身"的倒挂。
 * @param hour 可选。事件语义小时（见 EVENT_HOUR）。传了它才能保证同日时有序。
 */
function pushLog(applicationId, from, to, operatorId, operatorRole, reason, daysAgo, exactTime, hour) {
  statusLogs.push({
    application_id: applicationId,
    from_status: from,
    to_status: to,
    operator_id: operatorId,
    operator_role: operatorRole,
    reason,
    create_time: exactTime ?? at(daysAgo, hour ?? EVENT_HOUR.NOTIFY),
  })
}

/* ══ 给内置演示账号 student1 铺一条"有故事线"的投递 ─═
   🎤 答辩可讲：种子数据不只是"够多"，还要"够演"。
   student1 是演示主账号，它的「我的投递」页必须能一眼看到
   8 种状态的完整流水（含待确认 Offer 与面试中），
   否则学生端演示时只能看到"已投递"一种状态，讲不出状态机的价值。
   这里显式造 8 条并覆盖全部状态，再让随机循环去补足总量。 */
const demoStory = [
  ['SUBMITTED', 0],
  ['VIEWED', 2],
  ['INTERVIEWING', 5],
  ['OFFER_PENDING', 1],
  ['HIRED', 12],
  ['REJECTED', 8],
  ['WITHDRAWN', 15],
  ['EXPIRED', 20],
]
{
  const student = students[0]
  const resume = resumes[0]
  const myJobs = approvedJobs.filter((j) => j.company_id === 1 || j.company_id === 2)
  demoStory.forEach(([wantStatus, storyDaysAgo], idx) => {
    const job = myJobs[idx % myJobs.length]
    if (!job) return
    const key = `${student.id}-${job.id}`
    if (usedPairs.has(key)) return
    usedPairs.add(key)
    const company = companies.find((c) => c.id === job.company_id)
    /**
     * 演示故事线需要"固定的状态 + 大致的时间"，但**不能违反时序**：
     * 若该职位的 daysAgo 比故事情设定的投递时间还小（职位更新），
     * 就夹到职位发布之后 —— 保证「投递晚于发布」这个硬约束优先于"故事情的时间感"。
     * 这里用 Math.min 而非重采样：演示只 8 条，且需要与状态一一对应，不能随机。
     */
    const daysAgo = Math.min(storyDaysAgo, Math.max(0, job._daysAgo - 1))
    // 与随机部分同理：create_time 只算一次，并复用到起点日志上
    const appliedAt = at(daysAgo, EVENT_HOUR.APPLY)
    const app = {
      id: appId++,
      job_id: job.id,
      student_id: student.id,
      resume_id: resume.id,
      status: wantStatus,
      reject_reason: null,
      version: 0,
      create_time: appliedAt,
      update_time: appliedAt,
    }
    pushNotification(company.userId, `学生 ${student.realName} 投递了职位《${job.title}》，请及时查看简历`, daysAgo, EVENT_HOUR.APPLY)
    /**
     * ⚠️ 与随机部分同理：**先统一写起点日志**。
     *    早期这里只在"进入已查看及之后"的分支里写 SUBMITTED→VIEWED，
     *    于是 wantStatus === 'SUBMITTED' 的那条演示投递**完全没有状态日志**
     *    （自检报"缺失 8 条"就是它 + 随机部分的 7 条）。
     */
    pushLog(app.id, null, 'SUBMITTED', student.userId, 'STUDENT', '学生投递', daysAgo, appliedAt)

    if (['VIEWED', 'INTERVIEWING', 'OFFER_PENDING', 'HIRED', 'REJECTED'].includes(wantStatus)) {
      // 查看发生在投递**之后** 1 天 → after() 让 daysAgo 变小
      const viewDay = after(daysAgo, 1)
      pushLog(app.id, 'SUBMITTED', 'VIEWED', company.userId, 'COMPANY', '企业查看简历', viewDay, null, EVENT_HOUR.VIEW)
      pushNotification(student.userId, NOTICE_TEMPLATES.viewed(job.title), viewDay, EVENT_HOUR.VIEW)
    }
    if (wantStatus === 'WITHDRAWN') {
      app.reject_reason = 'STUDENT_WITHDRAWN'
      pushLog(app.id, 'SUBMITTED', 'WITHDRAWN', student.userId, 'STUDENT', '学生主动撤回', after(daysAgo, 1), null, EVENT_HOUR.WITHDRAW)
    }
    if (wantStatus === 'EXPIRED') {
      app.reject_reason = 'NOT_VIEWED_TIMEOUT'
      pushLog(app.id, 'SUBMITTED', 'EXPIRED', 0, 'SYSTEM', '15 天未查看超时', after(daysAgo, 1), null, EVENT_HOUR.EXPIRE)
    }
    if (wantStatus === 'REJECTED') {
      app.reject_reason = 'COMPANY_ELIMINATED'
      // 淘汰发生在查看**之后** 1 天（而查看已在投递后 1 天）→ 相对投递共 2 天
      pushLog(app.id, 'VIEWED', 'REJECTED', company.userId, 'COMPANY', '简历筛选未通过', after(daysAgo, 2), null, EVENT_HOUR.REJECT)
    }
    if (['INTERVIEWING', 'OFFER_PENDING', 'HIRED'].includes(wantStatus)) {
      // 与随机部分同构：INTERVIEWING 停在未出结果的一轮，其余走满三轮
      const targetRound = wantStatus === 'INTERVIEWING' ? 2 : 3
      for (let round = 1; round <= targetRound; round++) {
        const isLast = round === targetRound
        /**
         * 时光倒流陷阱：daysAgo 是"多少天前"，所以第 N 轮应该`after(daysAgo, round)`。
         * 邀约 → 确认 → 面试 → 反馈 的先后由 EVENT_HOUR 保证
         * （INVITE 15 < CONFIRM 16 < INTERVIEW 17.5 < FEEDBACK 18），
         * 即便 after() 把日期夹到同一天也仍然有序。
         * 早期把 confirm 写成与 interview 同一天而小时颠倒（20 点确认 14 点的面试），
         * 物理上不可能，已修正。
         */
        const inviteDay = after(daysAgo, round)
        const rec = {
          id: interviewId++,
          application_id: app.id,
          round,
          status: 'PASSED',
          interview_time: afterAt(inviteDay, 2, EVENT_HOUR.INTERVIEW, 30),
          location: pick(['腾讯会议：123-456-789', '公司 3F 会议室 A', '线上视频面试']),
          invite_time: at(inviteDay, EVENT_HOUR.INVITE),
          confirm_time: afterAt(inviteDay, 1, EVENT_HOUR.CONFIRM),
          feedback_time: afterAt(inviteDay, 3, EVENT_HOUR.FEEDBACK),
          version: 0,
        }
        if (isLast && wantStatus === 'INTERVIEWING') {
          // 演示重点：一条"待学生确认"的邀约，让 H5/PC 都能演"确认参加"
          rec.status = 'PENDING_CONFIRM'
          rec.interview_time = at(-2, EVENT_HOUR.INTERVIEW, 30) // 两天后
          rec.confirm_time = null
          rec.feedback_time = null
          pushNotification(student.userId, NOTICE_TEMPLATES.invited(round === 2 ? '复试' : '初试', job.title), after(inviteDay, 1), EVENT_HOUR.INVITE)
        } else {
          pushNotification(student.userId, NOTICE_TEMPLATES.passed(round === 1 ? '初试' : round === 2 ? '复试' : '终面', job.title), after(inviteDay, 3), EVENT_HOUR.FEEDBACK)
        }
        interviews.push(rec)
      }
      pushLog(app.id, 'VIEWED', 'INTERVIEWING', company.userId, 'COMPANY', '发起面试邀约', after(daysAgo, 2), null, EVENT_HOUR.INVITE)
      if (wantStatus === 'OFFER_PENDING') {
        pushLog(app.id, 'INTERVIEWING', 'OFFER_PENDING', company.userId, 'COMPANY', '终面通过，自动发出 Offer', after(daysAgo, 5), null, EVENT_HOUR.OFFER)
        pushNotification(student.userId, NOTICE_TEMPLATES.offer(job.title), after(daysAgo, 5))
      }
      if (wantStatus === 'HIRED') {
        pushLog(app.id, 'INTERVIEWING', 'OFFER_PENDING', company.userId, 'COMPANY', '终面通过，自动发出 Offer', after(daysAgo, 5), null, EVENT_HOUR.OFFER)
        pushLog(app.id, 'OFFER_PENDING', 'HIRED', student.userId, 'STUDENT', '学生接受 Offer', after(daysAgo, 6), null, EVENT_HOUR.HIRE)
        pushNotification(student.userId, NOTICE_TEMPLATES.offer(job.title), after(daysAgo, 5), EVENT_HOUR.OFFER)
        pushNotification(company.userId, NOTICE_TEMPLATES.hired(job.title), after(daysAgo, 6), EVENT_HOUR.HIRE)
      }
    }
    applications.push(app)
  })
  console.log(`   student1 演示故事线：${applications.length} 条（覆盖全部 8 种状态）`)
}

let guard = 0
while (applications.length < COUNTS.applications && guard++ < COUNTS.applications * 20) {
  const student = pick(students)
  const job = pick(approvedJobs)
  const pairKey = `${student.id}-${job.id}`
  if (usedPairs.has(pairKey)) continue
  usedPairs.add(pairKey)

  const company = companies.find((c) => c.id === job.company_id)
  /**
   * 投递时间必须晚于该职位的发布时间——用 applicationDaysAgo() 重采样，
   * 而不是独立再抽一次（早期那样做导致 56% 的"投递早于发布"脏数据）。
   */
  const daysAgo = applicationDaysAgo(job._daysAgo)
  /**
   * student1 近 16 天内的投递改用修订版。
   * 查看概率在原时机概率上加减，且夹在 0.08~0.92，避免某一份变成全看或全不看。
   */
  const useRevised = student.id === students[0].id && daysAgo <= 16
  const resume = useRevised
    ? resumes.find((r) => r.id === revisedResumeId)
    : resumes.find((r) => r.student_id === student.id && r.is_default === 1)
  /**
   * 距发布天数与 applicationDaysAgo() 用的是同一对 daysAgo，
   * 不能再独立抽一次，否则“晚投低已读”会和真实时序对不上。
   */
  const daysAfterPost = Math.max(0, job._daysAgo - daysAgo)
  const resumeBias = student.id === students[0].id ? (daysAgo <= 16 ? 0.16 : -0.16) : 0
  const status = sampleApplicationOutcome(daysAfterPost, resumeBias)

  let rejectReason = null
  const applyDay = daysAgo

  /**
   * ⚠️ 投递的 create_time 必须**只算一次**并复用到状态日志上（踩过）。
   *    `at()` 内部用 int(0,59) 生成随机秒，同一 daysAgo 调两次会得到不同时刻；
   *    若投递与"学生投递"日志各调一次，两者的先后就取决于秒级抖动，
   *    于是出现"状态日志早于投递本身"——这是全库时间倒挂的隐蔽来源之一。
   */
  const appliedAt = at(applyDay, EVENT_HOUR.APPLY)

  const app = {
    id: appId,
    job_id: job.id,
    student_id: student.id,
    resume_id: resume.id,
    status,
    reject_reason: null,
    version: 0,
    create_time: appliedAt,
    update_time: appliedAt,
  }

  // 企业侧收到投递的通知（所有投递都发）
  pushNotification(company.userId, `学生 ${student.realName} 投递了职位《${job.title}》，请及时查看简历`, applyDay, EVENT_HOUR.APPLY)

  /* ── 按状态推进故事线 ── */
  /**
   * ⚠️ 每条投递都**必须先落一条 SUBMITTED 状态日志**（自检踩出来的）：
   *    早期版本只在 `status === 'SUBMITTED'` 的分支里写这条日志，
   *    导致 VIEWED/INTERVIEWING/… 的投递**没有"起点"日志**，
   *    状态日志链断裂（实测 57 条 VIEWED 缺 SUBMITTED 日志）。
   *    状态日志是投递全链路审计的依据，起点缺失会让"这条投递怎么来的"无法追溯。
   */
  pushLog(app.id, null, 'SUBMITTED', student.userId, 'STUDENT', '学生投递', applyDay, appliedAt)

  if (status === 'SUBMITTED') {
    // 起点日志已在上方统一写入
  } else if (status === 'WITHDRAWN') {
    rejectReason = 'STUDENT_WITHDRAWN'
    pushLog(app.id, 'SUBMITTED', 'WITHDRAWN', student.userId, 'STUDENT', '学生主动撤回', after(applyDay, 1), null, EVENT_HOUR.WITHDRAW)
  } else if (status === 'EXPIRED') {
    /**
     * 这条分支只覆盖“尚未查看就超时”。已查看后的邀约超时走 REJECTED，
     * 不能在没有 VIEWED 日志时写 VIEWED_NO_INVITE_TIMEOUT。
     */
    rejectReason = 'NOT_VIEWED_TIMEOUT'
    pushLog(app.id, 'SUBMITTED', 'EXPIRED', 0, 'SYSTEM', '15 天未查看超时', after(applyDay, 1), null, EVENT_HOUR.EXPIRE)
  } else {
    /**
     * 进入"已查看"及之后：企业查看简历。
     * ⚠️ 查看必须在投递**之后** → 用 after()（daysAgo 变小才是"更晚"）。
     *    早期写成 `applyDay - int(1,3)`，把查看排到了投递之前，
     *    是全库 106 处时间倒挂的主要来源。
     *    delta 夹在 [1, max(1, applyDay-1)]：既保证"至少晚 1 天"，
     *    又不会因 applyDay 很小而压成同一时刻。
     *    ⚠️ 小时用 EVENT_HOUR.VIEW（> APPLY）：当 delta 被夹成 0（年轻投递）
     *       导致同一天时，靠小时保证"查看晚于投递"。
     */
    const viewDelta = Math.min(int(1, 3), Math.max(1, applyDay - 1))
    const viewDay = after(applyDay, viewDelta)
    pushLog(app.id, 'SUBMITTED', 'VIEWED', company.userId, 'COMPANY', '企业查看简历', viewDay, null, EVENT_HOUR.VIEW)
    pushNotification(student.userId, NOTICE_TEMPLATES.viewed(job.title), viewDay, EVENT_HOUR.VIEW)

    if (status === 'VIEWED') {
      // 到此为止
    } else if (status === 'REJECTED') {
      /**
       * REJECTED 有多条合法来路，种子数据必须**把原因分布开**，否则「拒绝归因」分析
       * 会退化成一句废话（实测曾 61 条 REJECTED 全部是 COMPANY_ELIMINATED）。
       *
       * 合法的 (status, reject_reason) 组合，直接照抄后端状态机，不臆造：
       *   COMPANY_ELIMINATED        ← InterviewService 面试淘汰 或 简历筛选淘汰（VIEWED→REJECTED）
       *   STUDENT_REJECTED          ← OfferPendingState.confirmOffer(accept=false)（学生拒绝 Offer）
       *   OFFER_CONFIRM_TIMEOUT     ← OfferPendingState.expire() / TimeoutScanTask Offer 超时
       *   INTERVIEW_CONFIRM_TIMEOUT ← TimeoutScanTask 面试邀约超时（见 INTERVIEWING→REJECTED 超时分支）
       * 前两者落在本分支，后两者分别由下面的"终面后拒绝"与"超时"子分支覆盖。
       */
      /**
       * 四个子分支，分别对应后端**真实存在**的四条 REJECTED 来路（照抄状态机，不臆造）：
       *   ① 简历筛选淘汰（VIEWED→REJECTED）        reason=COMPANY_ELIMINATED
       *   ② 面试淘汰（有 FAILED 记录，轮次 1~3）    reason=COMPANY_ELIMINATED
       *   ③ 终面后未接受 Offer（前三轮 PASSED）     reason=STUDENT_REJECTED / OFFER_CONFIRM_TIMEOUT
       *   ④ 面试流程超时（无 FAILED，卡在未出结果）  reason=INTERVIEW_CONFIRM_TIMEOUT / COMPANY_FEEDBACK_TIMEOUT
       */
      const path = weighted(
        ['screenRejected', 'eliminated', 'offerRejected', 'interviewTimeout'],
        [30, 40, 12, 18],
      )
      /**
       * ⚠️ 淘汰轮次必须**偏向后段**（踩过）：早期用 `int(1,3)` 均匀取，
       *    结果各轮通过率几乎持平（88% / 87% / 87%），
       *    而真实招聘规律是"越往后越难"。
       *    权重 3:4:5 让终面成为最容易被淘汰的一轮，
       *    这样"你初试没问题、卡在终面"这类洞察才有数据支撑。
       */
      const round = path === 'eliminated' ? weighted([1, 2, 3], [3, 4, 5]) : 3
      const roundName = round === 1 ? '初试' : round === 2 ? '复试' : '终面'
      const inviteDay = after(viewDay, Math.min(int(1, 4), Math.max(1, viewDay - 1)))

      if (path === 'screenRejected') {
        rejectReason = 'COMPANY_ELIMINATED'
        pushLog(app.id, 'VIEWED', 'REJECTED', company.userId, 'COMPANY', '简历筛选未通过', after(viewDay, 1), null, EVENT_HOUR.REJECT)
      } else if (path === 'eliminated') {
        rejectReason = 'COMPANY_ELIMINATED'
        /**
         * 轮次覆盖 1~3。
         * ⚠️ 早期写死 `int(1, 2)` —— 于是**终面永远不失败**，
         *    各轮通过率变成 82% → 80% → 100%（递增），
         *    "失败在哪一轮"这个洞察的故事完全讲不出来。轮次必须覆盖到终面。
         */
        interviews.push({
          id: interviewId++,
          application_id: app.id,
          round,
          status: 'FAILED',
          interview_time: afterAt(inviteDay, 2, EVENT_HOUR.INTERVIEW, 30),
          location: pick(['腾讯会议：123-456-789', '公司 3F 会议室 A', '线上视频面试']),
          invite_time: at(inviteDay, EVENT_HOUR.INVITE),
          confirm_time: afterAt(inviteDay, 1, EVENT_HOUR.CONFIRM),
          feedback_time: afterAt(inviteDay, 3, EVENT_HOUR.FEEDBACK),
          version: 0,
        })
        pushNotification(student.userId, NOTICE_TEMPLATES.invited(roundName, job.title), inviteDay, EVENT_HOUR.INVITE)
        pushNotification(student.userId, NOTICE_TEMPLATES.failed(roundName, job.title), after(inviteDay, 3), EVENT_HOUR.FEEDBACK)
        pushLog(app.id, 'INTERVIEWING', 'REJECTED', company.userId, 'COMPANY',
          `${roundName}未通过（企业淘汰）`, after(inviteDay, 3), null, EVENT_HOUR.FEEDBACK)
      } else if (path === 'offerRejected') {
        /**
         * 走到终面说明前两轮已通过；后端在这条路径上只会给
         * STUDENT_REJECTED（学生拒绝 Offer）或 OFFER_CONFIRM_TIMEOUT（Offer 超时未确认），
         * 见 OfferPendingState。**不会**是 COMPANY_ELIMINATED。
         */
        rejectReason = pick(['STUDENT_REJECTED', 'OFFER_CONFIRM_TIMEOUT'])
        for (let r = 1; r <= 3; r++) {
          const day = after(viewDay, r)
          interviews.push({
            id: interviewId++,
            application_id: app.id,
            round: r,
            status: 'PASSED',
            interview_time: afterAt(day, 2, EVENT_HOUR.INTERVIEW, 30),
            location: pick(['腾讯会议：123-456-789', '公司 3F 会议室 A', '线上视频面试']),
            invite_time: at(day, EVENT_HOUR.INVITE),
            confirm_time: afterAt(day, 1, EVENT_HOUR.CONFIRM),
            feedback_time: afterAt(day, 3, EVENT_HOUR.FEEDBACK),
            version: 0,
          })
        }
        pushLog(app.id, 'INTERVIEWING', 'OFFER_PENDING', company.userId, 'COMPANY', '终面通过，自动发出 Offer', after(viewDay, 4), null, EVENT_HOUR.OFFER)
        pushLog(app.id, 'OFFER_PENDING', 'REJECTED', student.userId, 'STUDENT',
          rejectReason === 'STUDENT_REJECTED' ? '学生拒绝 Offer' : 'Offer 3 天未确认，系统超时终止',
          after(viewDay, 5), null, EVENT_HOUR.HIRE)
      } else {
        /**
         * 模拟「面试流程因超时终止」——后端实现是
         * TimeoutScanTask 扫 INTERVIEWING → InterviewingState.expire()
         * → status=REJECTED，reason 由扫描任务给出。
         * 关键：**没有 FAILED 记录**（流程是被"卡住"而不是被淘汰），
         * 所以这里不能塞 round FAILED，否则与状态机语义矛盾。
         */
        const timeoutReason = pick(['INTERVIEW_CONFIRM_TIMEOUT', 'COMPANY_FEEDBACK_TIMEOUT'])
        const pendingConfirm = timeoutReason === 'INTERVIEW_CONFIRM_TIMEOUT'
        rejectReason = timeoutReason
        interviews.push({
          id: interviewId++,
          application_id: app.id,
          round,
          status: pendingConfirm ? 'PENDING_CONFIRM' : 'CONFIRMED',
          interview_time: afterAt(inviteDay, 2, EVENT_HOUR.INTERVIEW, 30),
          location: pick(['腾讯会议：123-456-789', '公司 3F 会议室 A', '线上视频面试']),
          invite_time: at(inviteDay, EVENT_HOUR.INVITE),
          confirm_time: pendingConfirm ? null : afterAt(inviteDay, 1, EVENT_HOUR.CONFIRM),
          feedback_time: null,
          version: 0,
        })
        pushLog(app.id, 'INTERVIEWING', 'REJECTED', 0, 'SYSTEM',
          pendingConfirm ? `${roundName}邀约 3 天未确认，系统超时终止` : `${roundName}面试 7 天无企业反馈，系统超时终止`,
          after(inviteDay, 5), null, EVENT_HOUR.EXPIRE)
      }
    } else {
      /* INTERVIEWING / OFFER_PENDING / HIRED 都要有面试记录，而且必须与状态自洽：
         - INTERVIEWING  → 最新一轮处于 PENDING_CONFIRM 或 CONFIRMED（未出结果）
         - OFFER_PENDING → 三轮全部 PASSED（终面通过后自动发 Offer）
         - HIRED         → 三轮全部 PASSED + 学生已接受
         这样前端"面试进度"展开后与投递状态完全一致，不会自相矛盾。 */
      const targetRound = status === 'INTERVIEWING' ? int(1, 3) : 3
      let remainingHours = int(40, 70) // 邀约时间往前推，保证确认时限未过
      for (let round = 1; round <= targetRound; round++) {
        const isLast = round === targetRound
        /**
         * 邀约必须发生在"查看"之后；且 邀约 → 确认 → 面试 → 反馈 必须严格递增。
         * 早期写法 `viewDay - round*int(2,4)` 会把邀约排到查看之前，
         * 且 confirm 与 interview 同日而小时倒置（20 点确认 14 点的面试），物理不可能。
         * 现在小时取自 EVENT_HOUR（INVITE 15 < CONFIRM 16 < INTERVIEW 17.5 < FEEDBACK 18），
         * 即使 delta 被夹成 0 落在同一天也仍然有序。
         */
        const gap = Math.min(round * int(1, 2), Math.max(1, viewDay - 1))
        const inviteDay = after(viewDay, gap)
        const record = {
          id: interviewId++,
          application_id: app.id,
          round,
          status: 'PASSED',
          interview_time: afterAt(inviteDay, 2, EVENT_HOUR.INTERVIEW, 30),
          location: pick(['腾讯会议：123-456-789', '公司 3F 会议室 A', '线上视频面试', `公司 ${int(2, 8)}F 面试间`]),
          invite_time: at(inviteDay, EVENT_HOUR.INVITE),
          confirm_time: afterAt(inviteDay, 1, EVENT_HOUR.CONFIRM),
          feedback_time: afterAt(inviteDay, 3, EVENT_HOUR.FEEDBACK),
          version: 0,
        }
        if (isLast && status === 'INTERVIEWING') {
          // 最后一轮还没走完：一半在等学生确认，一半已确认等企业反馈
          const pending = rnd() < 0.55
          record.status = pending ? 'PENDING_CONFIRM' : 'CONFIRMED'
          record.interview_time = at(-Math.floor(remainingHours / 24), EVENT_HOUR.INTERVIEW, 30)
          record.confirm_time = pending ? null : at(0, EVENT_HOUR.CONFIRM)
          record.feedback_time = null
          /**
           * 邀约通知的时间不能晚于"邀约本身"。
           * invariant：after(x, d) = max(0, x-d) <= x，所以 after(inviteDay,1) 一定 <= inviteDay，
           * 时间上不会早于邀约。早期这里直接传 inviteDay 之外的 Math.max(0, inviteDay-1) 是等价的，
           * 但用 after() 语义更清楚，避免以后有人改成 `inviteDay + 1` 把通知推到未来。
           */
          pushNotification(student.userId, NOTICE_TEMPLATES.invited(round === 1 ? '初试' : round === 2 ? '复试' : '终面', job.title), after(inviteDay, 1), EVENT_HOUR.INVITE)
          if (!pending) pushNotification(company.userId, NOTICE_TEMPLATES.confirmed(round === 1 ? '初试' : round === 2 ? '复试' : '终面', job.title), 0, EVENT_HOUR.CONFIRM)
        } else {
          pushNotification(student.userId, NOTICE_TEMPLATES.passed(round === 1 ? '初试' : round === 2 ? '复试' : '终面', job.title), after(inviteDay, 3), EVENT_HOUR.FEEDBACK)
        }
        interviews.push(record)
      }
      pushLog(app.id, 'VIEWED', 'INTERVIEWING', company.userId, 'COMPANY', '发起面试邀约', after(viewDay, 1), null, EVENT_HOUR.INVITE)

      if (status === 'OFFER_PENDING') {
        pushLog(app.id, 'INTERVIEWING', 'OFFER_PENDING', company.userId, 'COMPANY', '终面通过，自动发出 Offer', after(viewDay, 4), null, EVENT_HOUR.OFFER)
        pushNotification(student.userId, NOTICE_TEMPLATES.offer(job.title), after(viewDay, 4), EVENT_HOUR.OFFER)
      } else if (status === 'HIRED') {
        pushLog(app.id, 'INTERVIEWING', 'OFFER_PENDING', company.userId, 'COMPANY', '终面通过，自动发出 Offer', after(viewDay, 4), null, EVENT_HOUR.OFFER)
        pushLog(app.id, 'OFFER_PENDING', 'HIRED', student.userId, 'STUDENT', '学生接受 Offer', after(viewDay, 5), null, EVENT_HOUR.HIRE)
        pushNotification(student.userId, NOTICE_TEMPLATES.offer(job.title), after(viewDay, 4), EVENT_HOUR.OFFER)
        pushNotification(company.userId, NOTICE_TEMPLATES.hired(job.title), after(viewDay, 5), EVENT_HOUR.HIRE)
      }
    }
  }

  app.reject_reason = rejectReason
  applications.push(app)
  appId++
}

/** 企业审核 / 职位审核 通知（补足企业侧消息，让企业端铃铛也有数字） */
companies.forEach((c) => {
  if (c.auditStatus === 'APPROVED') {
    pushNotification(c.userId, NOTICE_TEMPLATES.companyAudited(c.companyName), int(5, 60))
  }
})
jobs.forEach((j) => {
  if (j.audit_status === 'APPROVED' && rnd() < 0.5) {
    const company = companies.find((c) => c.id === j.company_id)
    pushNotification(company.userId, NOTICE_TEMPLATES.jobAudited(j.title), int(1, 45))
  }
})

console.log(
  `   投递 ${applications.length} 条 · 面试记录 ${interviews.length} 条 · 通知 ${notifications.length} 条 · 状态日志 ${statusLogs.length} 条`,
)
const statusDist = {}
applications.forEach((a) => {
  statusDist[a.status] = (statusDist[a.status] ?? 0) + 1
})
console.log('   状态分布：', Object.entries(statusDist).map(([k, v]) => `${k}=${v}`).join(' '))
// 内置账号的投递情况（演示要用）
const demoApps = applications.filter((a) => a.student_id === 1)
console.log(`   student1 的投递：${demoApps.length} 条（${demoApps.map((a) => a.status).join(', ')}）`)
console.log('   完成\n')

/* ══════════════ 6. 公告 ══════════════ */
console.log('【6/9】生成公告…')
const announcements = [
  { title: '欢迎使用校园直聘平台', content: '平台已上线，祝同学们都能找到心仪的工作！\n\n学生可浏览职位、投递简历、接收面试邀约；企业可发布职位、查看简历并推进面试流程。', publisher_id: 1, publish_time: at(30, 9) },
  { title: '2026 届秋季校园招聘正式启动', content: '本次秋招共 18 家优质企业参与，提供 100+ 个技术与非技术岗位。\n\n建议同学们先完善简历（教育经历 + 项目经历 + 技能清单 + PDF 附件），再进行投递。', publisher_id: 1, publish_time: at(12, 10) },
  { title: '简历投递规则说明', content: '为保障企业与学生的双向体验，平台设定了以下规则：\n\n1. 每日最多投递 10 个职位；\n2. 同一职位有进行中的投递时不可重复投递；\n3. 撤回投递后该职位进入 7 天冷却期；\n4. 面试邀约需在 3 天内确认，超时自动失效。', publisher_id: 1, publish_time: at(6, 15) },
  { title: 'AI 简历诊断功能上线', content: '平台已接入 AI 能力，可在「学生端 → 简历管理」使用「AI 简历诊断」，自动读取你的结构化简历并输出改进建议。\n\n此外企业端支持「AI 生成 JD」，管理端支持模型热切换。', publisher_id: 1, publish_time: at(3, 11) },
  { title: '面试流程与 Offer 确认提醒', content: '面试固定三轮：初试 → 复试 → 终面。\n\n终面通过后系统会自动发出 Offer，请同学们在 3 天内确认或拒绝，超时视为放弃。', publisher_id: 1, publish_time: at(1, 16) },
]
console.log(`   公告 ${announcements.length} 条`)
console.log('   完成\n')

/* ══════════════ 7. 写入数据库 ══════════════ */
console.log('【7/9】写入数据库（schema 自适应按列交集插入）…')

const cols = {}
for (const t of ['sys_user', 'student', 'company', 'job', 'resume', 'application', 'interview_record', 'notification', 'announcement', 'application_status_log']) {
  cols[t] = await columnsOf(t)
}

const insertUser = makeInserter('sys_user', cols.sys_user)
const insertStudent = makeInserter('student', cols.student)
const insertCompany = makeInserter('company', cols.company)
const insertJob = makeInserter('job', cols.job)
const insertResume = makeInserter('resume', cols.resume)
const insertApplication = makeInserter('application', cols.application)
const insertInterview = makeInserter('interview_record', cols.interview_record)
const insertNotification = makeInserter('notification', cols.notification)
const insertAnnouncement = makeInserter('announcement', cols.announcement)
const insertLog = makeInserter('application_status_log', cols.application_status_log)

/** 分批插入，避免单条 SQL 过大超过 max_allowed_packet */
async function batchInsert(fn, rows, size = 200) {
  for (let i = 0; i < rows.length; i += size) {
    await fn(rows.slice(i, i + size))
  }
}

await batchInsert(insertUser, newUsers)
await batchInsert(insertUser, companyUsers)
await batchInsert(insertStudent, students.map((s) => ({
  id: s.id,
  user_id: s.userId,
  real_name: s.realName,
  major: s.major,
  graduation_year: s.graduationYear,
  education: s.education,
})))
await batchInsert(insertCompany, companies.map((c) => ({
  id: c.id,
  user_id: c.userId,
  company_name: c.companyName,
  license_url: `/uploads/license/202610/demo-${c.id}.png`,
  audit_status: c.auditStatus,
  reject_reason: c.rejectReason,
})))
await batchInsert(insertJob, jobs, 100)
await batchInsert(insertResume, resumes, 100)
await batchInsert(insertApplication, applications, 100)
await batchInsert(insertInterview, interviews, 100)
await batchInsert(insertNotification, notifications, 100)
await batchInsert(insertLog, statusLogs, 100)

// 公告：先清空再灌（保留可预测的 5 条）
await clearTable('announcement')
await batchInsert(insertAnnouncement, announcements)

console.log('   完成\n')

/* ══════════════ 8. 自检 ══════════════ */
console.log('【8/9】数据自检…')
const checks = [
  ['学生数', 'SELECT COUNT(*) c FROM student', COUNTS.students],
  ['企业数', 'SELECT COUNT(*) c FROM company', COUNTS.companies],
  ['职位数', 'SELECT COUNT(*) c FROM job', COUNTS.jobs],
  ['投递数', 'SELECT COUNT(*) c FROM application', COUNTS.applications],
  ['简历数', 'SELECT COUNT(*) c FROM resume', COUNTS.students + 1],
]
let allOk = true
for (const [label, sql, expect] of checks) {
  const [[row]] = await conn.query(sql)
  const ok = Number(row.c) === expect
  if (!ok) allOk = false
  console.log(`   ${ok ? '✅' : '❌'} ${label}：${row.c}（期望 ${expect}）`)
}

// 关键一致性断言：不该出现"已录用但没有面试记录"这类自相矛盾
const [[inconsistent]] = await conn.query(`
  SELECT COUNT(*) c FROM application a
  WHERE a.status IN ('OFFER_PENDING','HIRED')
    AND NOT EXISTS (SELECT 1 FROM interview_record i WHERE i.application_id = a.id AND i.round = 3 AND i.status = 'PASSED')
`)
console.log(`   ${Number(inconsistent.c) === 0 ? '✅' : '❌'} OFFER_PENDING/HIRED 都有终面 PASSED 记录（异常 ${inconsistent.c} 条）`)
if (Number(inconsistent.c) !== 0) allOk = false

const [[dupPair]] = await conn.query(`
  SELECT COUNT(*) c FROM (SELECT student_id, job_id FROM application GROUP BY student_id, job_id HAVING COUNT(*) > 1) t
`)
console.log(`   ${Number(dupPair.c) === 0 ? '✅' : '❌'} (student_id, job_id) 无重复投递（重复 ${dupPair.c} 组）`)
if (Number(dupPair.c) !== 0) allOk = false

const [[orphan]] = await conn.query(`
  SELECT COUNT(*) c FROM application a LEFT JOIN job j ON j.id = a.job_id WHERE j.id IS NULL
`)
console.log(`   ${Number(orphan.c) === 0 ? '✅' : '❌'} 投递都能关联到职位（孤儿 ${orphan.c} 条）`)
if (Number(orphan.c) !== 0) allOk = false

// 近 7 天趋势（管理端看板依赖它"活"起来）
const [trend] = await conn.query(`
  SELECT DATE(create_time) d, COUNT(*) c FROM application
  WHERE create_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)
  GROUP BY DATE(create_time) ORDER BY d
`)
console.log(`   ✅ 近 7 天投递趋势：${trend.map((t) => `${fmt(new Date(t.d)).slice(5, 10)}=${t.c}`).join(' ')}`)

/**
 * ⚠️ 下面 4 条断言都是"踩过坑之后补上的"——它们各自对应一个真实发生过的缺陷：
 *    ① 账号命名：文档要求 student1..52 / company1..18，
 *       早期误写成 stu002…，导致按文档演示时"student2 登录不上"。
 *    ② 企业三态：早期 off-by-one 让"已驳回"分支永不命中，
 *       管理端「已驳回」Tab 恒为空、C19 演示动线无法演示。
 *    ③ 状态日志起点：早期只在 SUBMITTED 分支写起点日志，
 *       导致 57 条 VIEWED 投递**没有起点日志**，审计链断裂。
 */
const [[naming]] = await conn.query(`
  SELECT
    (SELECT COUNT(*) FROM sys_user WHERE role_key='STUDENT' AND username REGEXP '^student[0-9]+$') AS stuOk,
    (SELECT COUNT(*) FROM sys_user WHERE role_key='STUDENT') AS stuTotal,
    (SELECT COUNT(*) FROM sys_user WHERE role_key='COMPANY' AND username REGEXP '^company[0-9]+$') AS compOk,
    (SELECT COUNT(*) FROM sys_user WHERE role_key='COMPANY') AS compTotal
`)
const namingOk = Number(naming.stuOk) === Number(naming.stuTotal) && Number(naming.compOk) === Number(naming.compTotal)
console.log(
  `   ${namingOk ? '✅' : '❌'} 账号命名符合文档（student1..N / company1..N）：` +
    `student ${naming.stuOk}/${naming.stuTotal} · company ${naming.compOk}/${naming.compTotal}`,
)
if (!namingOk) allOk = false

const [auditDist] = await conn.query(`SELECT audit_status, COUNT(*) c FROM company GROUP BY audit_status`)
const auditMap = Object.fromEntries(auditDist.map((r) => [r.audit_status, Number(r.c)]))
const auditOk = auditMap.APPROVED > 0 && auditMap.PENDING > 0 && auditMap.REJECTED > 0
console.log(
  `   ${auditOk ? '✅' : '❌'} 企业审核三态齐备（管理端三个 Tab 都有数据）：` +
    `已通过=${auditMap.APPROVED ?? 0} 待审核=${auditMap.PENDING ?? 0} 已驳回=${auditMap.REJECTED ?? 0}`,
)
if (!auditOk) allOk = false

const [[noStart]] = await conn.query(`
  SELECT COUNT(*) c FROM application a
  WHERE NOT EXISTS (
    SELECT 1 FROM application_status_log l
     WHERE l.application_id = a.id AND l.to_status = 'SUBMITTED')
`)
console.log(`   ${Number(noStart.c) === 0 ? '✅' : '❌'} 每条投递都有 SUBMITTED 起点状态日志（缺失 ${noStart.c} 条）`)
if (Number(noStart.c) !== 0) allOk = false

/** 状态机不变量：到达某阶段者必须已经过前序阶段（这是漏斗图可信的前提） */
const [[chain]] = await conn.query(`
  SELECT
    (SELECT COUNT(*) FROM application a WHERE a.status='HIRED'
       AND NOT EXISTS (SELECT 1 FROM application_status_log l WHERE l.application_id=a.id AND l.to_status='OFFER_PENDING')) AS hiredNoOffer,
    (SELECT COUNT(*) FROM application a WHERE a.status='HIRED'
       AND NOT EXISTS (SELECT 1 FROM application_status_log l WHERE l.application_id=a.id AND l.to_status='INTERVIEWING')) AS hiredNoIv,
    (SELECT COUNT(*) FROM application a WHERE a.status IN ('INTERVIEWING','OFFER_PENDING','HIRED')
       AND NOT EXISTS (SELECT 1 FROM application_status_log l WHERE l.application_id=a.id AND l.to_status='VIEWED')) AS ivNoViewed
`)
const chainOk = Number(chain.hiredNoOffer) === 0 && Number(chain.hiredNoIv) === 0 && Number(chain.ivNoViewed) === 0
console.log(
  `   ${chainOk ? '✅' : '❌'} 状态机推进链完整（HIRED 必经 OFFER_PENDING/INTERVIEWING，面试必经 VIEWED）：` +
    `异常 录用无Offer=${chain.hiredNoOffer} 录用无面试=${chain.hiredNoIv} 面试无查看=${chain.ivNoViewed}`,
)
if (!chainOk) allOk = false

/**
 * ⏱️ 时序单调性（新增，因为踩过大坑）：
 *    状态日志必须按"发生顺序"时间递增 —— 后写入的日志时间不得早于前一条。
 *
 *    早期 seed 把方向写反了（把"投递后 1 天"写成 `daysAgo - 1`，
 *    而 daysAgo 越小才越晚），实测产生 **106 处**时间倒挂，
 *    直接导致"投递→已读耗时"算出 -7 小时这种不可能的值，
 *    也让所有基于时间的洞察（响应速度、时机关联）全部失真。
 *
 *    这条自检就是防止它再回来：只要倒挂，种子脚本直接失败。
 */
const [[inversions]] = await conn.query(`
  SELECT COUNT(*) c
  FROM application_status_log a
  JOIN application_status_log b
    ON b.application_id = a.application_id AND b.id > a.id
  WHERE b.create_time < a.create_time
`)
const timeOk = Number(inversions.c) === 0
console.log(
  `   ${timeOk ? '✅' : '❌'} 状态日志时间单调递增（无倒挂）：异常 ${inversions.c} 处（期望 0）`,
)
if (!timeOk) allOk = false

/** 投递的起点日志必须与 application.create_time 一致（不能早于它） */
const [[logBeforeApp]] = await conn.query(`
  SELECT COUNT(*) c
  FROM application a
  JOIN application_status_log l
    ON l.application_id = a.id AND l.from_status IS NULL AND l.to_status = 'SUBMITTED'
  WHERE l.create_time < a.create_time
`)
const startOk = Number(logBeforeApp.c) === 0
console.log(
  `   ${startOk ? '✅' : '❌'} 起点日志不早于投递本身：异常 ${logBeforeApp.c} 条（期望 0）`,
)
if (!startOk) allOk = false

/**
 * 面试记录四时间戳必须严格有序：邀约 < 确认 < 面试 < 反馈。
 * 早期 confirm_time 与 interview_time 同日而小时颠倒（20 点确认 14 点的面试），物理不可能。
 */
const [[badIv]] = await conn.query(`
  SELECT COUNT(*) c FROM interview_record
  WHERE (confirm_time IS NOT NULL AND confirm_time <= invite_time)
     OR (feedback_time IS NOT NULL AND feedback_time <= interview_time)
     OR (interview_time <= invite_time)
`)
const ivOk = Number(badIv.c) === 0
console.log(
  `   ${ivOk ? '✅' : '❌'} 面试记录时序合理（邀约→确认→面试→反馈）：异常 ${badIv.c} 条（期望 0）`,
)
if (!ivOk) allOk = false

/**
 * 🔒 (status, reject_reason) 合法性 + 原因分布。
 *
 * 为什么需要这条自检：`reject_reason` 是**枚举字符串**，但它必须与 `status` 语义匹配。
 * 数据库层面没有外键约束能阻止「企业淘汰」被塞进一个「学生撤回」的投递里，
 * 而这类脏数据会让"拒绝归因"给出完全错误的结论。
 *
 * 合法组合**照抄后端状态机**（不是猜的）：
 *   WITHDRAWN → STUDENT_WITHDRAWN                        (SubmittedState/ViewedState.withdraw)
 *   EXPIRED   → NOT_VIEWED_TIMEOUT                       (SubmittedState.expire)
 *               VIEWED_NO_INVITE_TIMEOUT                 (ViewedState.expire)
 *   REJECTED  → COMPANY_ELIMINATED                       (InterviewService 淘汰 / 简历筛选)
 *               STUDENT_REJECTED                         (OfferPendingState.confirmOffer false)
 *               OFFER_CONFIRM_TIMEOUT                    (OfferPendingState.expire)
 *               INTERVIEW_CONFIRM_TIMEOUT                (TimeoutScanTask 面试邀约超时)
 *               COMPANY_FEEDBACK_TIMEOUT                 (TimeoutScanTask 企业反馈超时)
 * 其余行为非法（含 status 非终态却带 reason）。
 */
const LEGAL_REASONS = {
  WITHDRAWN: ['STUDENT_WITHDRAWN'],
  EXPIRED: ['NOT_VIEWED_TIMEOUT', 'VIEWED_NO_INVITE_TIMEOUT'],
  REJECTED: [
    'COMPANY_ELIMINATED',
    'STUDENT_REJECTED',
    'OFFER_CONFIRM_TIMEOUT',
    'INTERVIEW_CONFIRM_TIMEOUT',
    'COMPANY_FEEDBACK_TIMEOUT',
  ],
}
const [reasonPairs] = await conn.query(
  `SELECT status, COALESCE(reject_reason,'(null)') AS reason, COUNT(*) AS c
     FROM application GROUP BY status, reason`,
)
const illegal = reasonPairs.filter((r) => {
  if (r.reason === '(null)') return false
  const allowed = LEGAL_REASONS[r.status]
  return !allowed || !allowed.includes(r.reason)
})
const reasonOk = illegal.length === 0
console.log(
  `   ${reasonOk ? '✅' : '❌'} reject_reason 与 status 语义匹配：非法组合 ${illegal.length} 种` +
    (illegal.length ? ` → ${illegal.map((i) => `${i.status}+${i.reason}`).join(', ')}` : ''),
)
if (!reasonOk) allOk = false

/**
 * 📊 拒绝原因**分布度**：REJECTED 的原因若全挤在一个值上，
 *    "拒绝归因"洞察就退化成废话（实测曾 61 条全是 COMPANY_ELIMINATED）。
 *    这里只做**提示**不判失败——原因单一也可能是真实分布，不应据此让种子失败。
 */
const rejectedReasons = reasonPairs.filter((r) => r.status === 'REJECTED')
console.log(
  `   ℹ️ REJECTED 原因分布（${rejectedReasons.length} 种）：` +
    rejectedReasons.map((r) => `${r.reason}=${r.c}`).join(' '),
)
if (rejectedReasons.length < 3) {
  console.log('      ⚠️ 少于 3 种原因，拒绝归因的演示效果会偏弱')
}

/**
 * 🕒 投递不得早于职位发布。
 *
 * 这是一条**业务上不可能违反**的约束——"职位还没发布，学生就投了"没有任何解释空间。
 * 但数据库层面没有外键或 CHECK 能表达"投递时间 > 职位时间"，所以必须在种子脚本里守住。
 *
 * 实测踩坑：早期 job.create_time 与 application.create_time 各自独立随机取，
 * 结果 330 条里 **183 条（56%）** 是"投递早于发布"，
 * 直接让「投递时机 vs 已读率」洞察的可用样本从 330 掉到 179，
 * 并且让第一桶数量在接口与 SQL 之间反复对不上，排查了很久才定位到是数据问题而非代码问题。
 */
const [[earlyApply]] = await conn.query(`
  SELECT COUNT(*) c
  FROM application a
  JOIN job j ON j.id = a.job_id
  WHERE a.create_time < j.create_time
`)
const earlyOk = Number(earlyApply.c) === 0
console.log(
  `   ${earlyOk ? '✅' : '❌'} 投递不早于职位发布（时序不变量）：异常 ${earlyApply.c} 条（期望 0）`,
)
if (!earlyOk) allOk = false

/**
 * 阶段 0.6：已读率必须随投递变晚而下降。
 * 这是演示构造的相关性，不是从真实招聘里观测到的。口径与洞察接口一致：
 * 完整 24 小时截断，负值（投递早于发布）不进桶。
 */
const [timingBuckets] = await conn.query(`
  SELECT
    CASE
      WHEN dd <= 3 THEN 1
      WHEN dd <= 7 THEN 2
      WHEN dd <= 14 THEN 3
      ELSE 4
    END AS ord,
    COUNT(*) AS applied,
    SUM(viewed) AS viewed
  FROM (
    SELECT
      TRUNCATE(TIMESTAMPDIFF(MINUTE, j.create_time, a.create_time) / 1440, 0) AS dd,
      EXISTS (
        SELECT 1 FROM application_status_log l
        WHERE l.application_id = a.id AND l.to_status = 'VIEWED'
      ) AS viewed
    FROM application a
    JOIN job j ON j.id = a.job_id
  ) t
  WHERE dd >= 0
  GROUP BY ord
  ORDER BY ord
`)
const timingRates = timingBuckets.map((row) => Number(row.viewed) / Number(row.applied))
const timingEnough = timingBuckets.length >= 3 && timingBuckets.every((row) => Number(row.applied) >= 20)
const timingDecreasing = timingRates.every((rate, i) => i === 0 || rate < timingRates[i - 1])
const timingSpread = timingRates.length > 1
  ? (Math.max(...timingRates) - Math.min(...timingRates)) * 100
  : 0
const timingOk = timingEnough && timingDecreasing && timingSpread > 15
console.log(
  `   ${timingOk ? '✅' : '❌'} 时机已读率递减（演示构造）：` +
    timingBuckets.map((row) => `${row.ord}=${((100 * row.viewed) / row.applied).toFixed(1)}%/${row.applied}`).join(' ') +
    `，极差 ${timingSpread.toFixed(1)} 个百分点`,
)
if (!timingOk) allOk = false

/**
 * student1 的两份简历都必须有足够投递，且修订版已读率更高。
 * 这是演示构造，用来让简历效果页有可核对的数字，不是真实 A/B 结果。
 */
const [resumeEffect] = await conn.query(`
  SELECT r.title,
         COUNT(a.id) AS applied,
         SUM(EXISTS (
           SELECT 1 FROM application_status_log l
           WHERE l.application_id = a.id AND l.to_status = 'VIEWED'
         )) AS viewed
  FROM resume r
  LEFT JOIN application a ON a.resume_id = r.id AND a.student_id = 1
  WHERE r.student_id = 1
  GROUP BY r.id, r.title
  ORDER BY r.create_time, r.id
`)
const effectEnough = resumeEffect.length >= 2 && resumeEffect.every((row) => Number(row.applied) >= 3)
const effectRates = resumeEffect.map((row) => Number(row.applied) ? Number(row.viewed) / Number(row.applied) : 0)
const effectOk = effectEnough && effectRates[effectRates.length - 1] > effectRates[0]
console.log(
  `   ${effectOk ? '✅' : '❌'} student1 修订版已读率更高：` +
    resumeEffect.map((row) => `${row.title}=${row.viewed}/${row.applied}`).join(' '),
)
if (!effectOk) allOk = false

console.log('   完成\n')

/* ══════════════ 9. 汇总 ══════════════ */
console.log('【9/9】汇总')
const [[totals]] = await conn.query(`
  SELECT
    (SELECT COUNT(*) FROM student) AS students,
    (SELECT COUNT(*) FROM company) AS companies,
    (SELECT COUNT(*) FROM job) AS jobs,
    (SELECT COUNT(*) FROM application) AS applications,
    (SELECT COUNT(*) FROM interview_record) AS interviews,
    (SELECT COUNT(*) FROM notification) AS notifications,
    (SELECT COUNT(*) FROM application_status_log) AS logs,
    (SELECT COUNT(*) FROM resume) AS resumes
`)
console.log(`   最终数据量：学生 ${totals.students} · 企业 ${totals.companies} · 职位 ${totals.jobs} · 简历 ${totals.resumes}`)
console.log(`               投递 ${totals.applications} · 面试 ${totals.interviews} · 通知 ${totals.notifications} · 状态日志 ${totals.logs}`)
console.log('\n🎉 种子数据灌入完成')
console.log('   演示账号（密码均为 123456）：admin / student1 / company1 / company2')
console.log('   ⚠️ 注意是 123456 而不是 admin123（文档有误，data.sql 里四个密文相同）')
if (!allOk) {
  console.error('\n❌ 存在自检未通过项，请检查上面的输出')
  process.exitCode = 1
}

await conn.end()
