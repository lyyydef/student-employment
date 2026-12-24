/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次一联调冒烟脚本（一次性验证工具，非交付物）
 *
 * 验证项：
 *  1. 登录返回 LoginVO 结构（含双 token + user）
 *  2. 时间字段序列化格式（确认 ISO 'T' 还是空格分隔）
 *  3. /auth/me 透传
 *  4. 刷新轮换：refresh → 新 access + 新 refresh 均可用
 *  5. 并发 401 场景的后端行为：旧 accessToken 在刷新后是否仍可用
 *     （决定前端"单飞刷新"是否必需）
 *  6. 停用账号 / 错误密码的 HTTP 状态与响应体
 *  7. 业务码 1001~1004 的 HTTP 状态码（验证前端映射策略）
 *
 * 运行：node scripts/smoke.mjs      （需要 vite dev + 后端同时在线）
 */
const BASE = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'

const out = []
const log = (...a) => {
  const line = a.join(' ')
  out.push(line)
  console.log(line)
}

async function req(method, path, { body, token } = {}) {
  const res = await fetch(`${BASE}${path}`, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  })
  const text = await res.text()
  let json = null
  try {
    json = JSON.parse(text)
  } catch {
    /* 非 JSON */
  }
  return { status: res.status, json, text }
}

/* ── 1. 登录 ── */
log('\n=== 1. 登录 student1 ===')
const login = await req('POST', '/auth/login', { body: { username: 'student1', password: '123456' } })
log('HTTP', login.status)
if (login.json?.code !== 200) {
  log('登录失败：', login.text)
  process.exit(1)
}
const { accessToken: at1, refreshToken: rt1, expiresIn, user } = login.json.data
log('tokenType=', login.json.data.tokenType, 'expiresIn=', expiresIn)
log('user.roleKey =', user.roleKey, '| studentId =', user.studentId, '| realName =', user.realName, '| major =', user.major)
log('user 字段：', Object.keys(user).join(','))

/* ── 2. 时间序列化格式 ── */
log('\n=== 2. 时间字段序列化格式 ===')
const jobs = await req('GET', '/jobs?pageNum=1&pageSize=1')
const createTime = jobs.json?.data?.list?.[0]?.createTime
log('job.createTime =', JSON.stringify(createTime))
log('含 "T" 分隔符 =', typeof createTime === 'string' && createTime.includes('T'))

/* ── 3. /auth/me ── */
log('\n=== 3. GET /auth/me ===')
const me = await req('GET', '/auth/me', { token: at1 })
log('HTTP', me.status, '| username =', me.json?.data?.username, '| companyName =', me.json?.data?.companyName)

/* ── 4. 刷新轮换 ── */
log('\n=== 4. POST /auth/refresh ===')
const refreshed = await req('POST', '/auth/refresh', { body: { refreshToken: rt1 } })
log('HTTP', refreshed.status, '| code =', refreshed.json?.code)
const at2 = refreshed.json?.data?.accessToken
const rt2 = refreshed.json?.data?.refreshToken
log('新 accessToken 与旧的不同 =', !!at2 && at2 !== at1)
log('新 refreshToken 与旧的不同 =', !!rt2 && rt2 !== rt1)

/* ── 5. 旧 accessToken 在刷新后是否仍可用（决定单飞刷新是否必需）── */
log('\n=== 5. 刷新后旧 accessToken 可用性 ===')
const afterRefresh = await req('GET', '/auth/me', { token: at1 })
log('旧 accessToken 调 /auth/me → HTTP', afterRefresh.status)

/* ── 6. 错误密码 & 封禁账号响应形态 ── */
log('\n=== 6. 登录失败响应形态 ===')
const bad = await req('POST', '/auth/login', { body: { username: 'student1', password: 'wrong-password' } })
log('错误密码 → HTTP', bad.status, '| body =', bad.text?.slice(0, 120))
const nosuch = await req('POST', '/auth/login', { body: { username: 'nobody999', password: '123456' } })
log('不存在用户 → HTTP', nosuch.status, '| body =', nosuch.text?.slice(0, 120))

/* ── 7. 无 token / 坏 token 访问受保护接口 ── */
log('\n=== 7. 未认证访问受保护接口 ===')
const noToken = await req('GET', '/notifications/unread-count')
log('无 token → HTTP', noToken.status, '| body =', noToken.text?.slice(0, 140))
const badToken = await req('GET', '/notifications/unread-count', { token: 'garbage.token.value' })
log('坏 token → HTTP', badToken.status, '| body =', badToken.text?.slice(0, 140))

/* ── 8. 业务码 1001~1004 的 HTTP 状态码验证（用 1004 重复投递最易触发）── */
log('\n=== 8. 业务码 1004（重复投递）HTTP 状态 ===')
const apply1 = await req('POST', '/applications', { token: at2, body: { jobId: 3 } })
log('首次投递 jobId=3 → HTTP', apply1.status, '| code =', apply1.json?.code, '| data.status =', apply1.json?.data?.status)
const apply2 = await req('POST', '/applications', { token: at2, body: { jobId: 3 } })
log('重复投递 jobId=3 → HTTP', apply2.status, '| code =', apply2.json?.code, '| message =', apply2.json?.message)

/* ── 9. 角色越权 ── */
log('\n=== 9. 学生访问管理员接口 ===')
const adminAsStudent = await req('GET', '/admin/users?pageNum=1&pageSize=1', { token: at2 })
log('学生调 /admin/users → HTTP', adminAsStudent.status, '| body =', adminAsStudent.text?.slice(0, 140))

/* ── 10. 企业账号 companyName 展示字段 ── */
log('\n=== 10. 企业登录字段 ===')
const cLogin = await req('POST', '/auth/login', { body: { username: 'company1', password: '123456' } })
const cUser = cLogin.json?.data?.user
log('company1 → roleKey =', cUser?.roleKey, '| companyId =', cUser?.companyId, '| companyName =', cUser?.companyName, '| auditStatus =', cUser?.companyAuditStatus)

log('\n=== DONE ===')
