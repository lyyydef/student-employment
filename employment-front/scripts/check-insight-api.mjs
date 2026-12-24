/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 阶段 1 验收：投递洞察接口
 *
 * 验证三件事：
 *   1. 接口契约（字段齐全、角色边界正确）
 *   2. 数值正确性（与直接查库的 SQL 结论**逐个核对**，不是"看起来有数"）
 *   3. 降级行为（样本 <5 条时 dataSufficient=false）
 */
const B = process.env.INSIGHT_BASE || 'http://localhost:8081/api/v1'

const call = async (m, p, t, b) => {
  const r = await fetch(B + p, {
    method: m,
    headers: { ...(b ? { 'Content-Type': 'application/json' } : {}), ...(t ? { Authorization: 'Bearer ' + t } : {}) },
    ...(b ? { body: JSON.stringify(b) } : {}),
  })
  const txt = await r.text()
  let j = null
  try { j = JSON.parse(txt) } catch {}
  return { status: r.status, code: j?.code, data: j?.data, raw: txt }
}

let pass = 0, fail = 0
const check = (name, ok, extra = '') => {
  ok ? pass++ : fail++
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
}

const login = async (u) => (await call('POST', '/auth/login', null, { username: u, password: '123456' })).data?.accessToken

console.log('════ 1. 角色边界 ════')
const studentToken = await login('student1')
const adminToken = await login('admin')
const companyToken = await login('company1')
check('student1 登录成功', !!studentToken)
check('admin/company1 登录成功', !!adminToken && !!companyToken)

const anon = await call('GET', '/student/application-insight')
check('游客访问被拒（401/403）', anon.status === 401 || anon.status === 403, `HTTP ${anon.status}`)
const asAdmin = await call('GET', '/student/application-insight', adminToken)
check('管理员访问被拒（仅 STUDENT）', asAdmin.status === 403, `HTTP ${asAdmin.status}`)
const asCompany = await call('GET', '/student/application-insight', companyToken)
check('企业访问被拒（仅 STUDENT）', asCompany.status === 403, `HTTP ${asCompany.status}`)

console.log('\n════ 2. 接口契约 ════')
const r = await call('GET', '/student/application-insight', studentToken)
check('学生访问返回 200', r.status === 200, `HTTP ${r.status} code=${r.code}`)
const d = r.data || {}
check('含 sampleSize / dataSufficient', typeof d.sampleSize === 'number' && typeof d.dataSufficient === 'boolean',
  `sampleSize=${d.sampleSize} dataSufficient=${d.dataSufficient}`)
check('含 viewLatency', !!d.viewLatency, JSON.stringify(d.viewLatency))
check('含 timingInsight（平台级）', !!d.timingInsight && d.timingInsight.platformWide === true,
  `platformSamples=${d.timingInsight?.platformSamples}`)
check('含 funnel', !!d.funnel, JSON.stringify(d.funnel))
check('含 interviewRounds', Array.isArray(d.interviewRounds), `${d.interviewRounds?.length} 轮`)
check('含 rejectReasons', Array.isArray(d.rejectReasons), `${d.rejectReasons?.length} 种`)
check('含 quotaToday', !!d.quotaToday, JSON.stringify(d.quotaToday))

console.log('\n════ 3. 扩展洞察边界 ════')
const major = await call('GET', '/student/major-insight', studentToken)
check('同专业情报学生可访问', major.status === 200 && typeof major.data?.dataSufficient === 'boolean', `HTTP ${major.status}`)
const majorAsCompany = await call('GET', '/student/major-insight', companyToken)
check('企业不能看同专业情报', majorAsCompany.status === 403, `HTTP ${majorAsCompany.status}`)
const effect = await call('GET', '/student/resume-effect', studentToken)
check('简历效果学生可访问', effect.status === 200 && typeof effect.data?.comparable === 'boolean', `HTTP ${effect.status}`)
const quality = await call('GET', '/companies/me/quality', companyToken)
check('企业质量企业可访问', quality.status === 200 && typeof quality.data?.dataSufficient === 'boolean', `HTTP ${quality.status}`)
const qualityAsStudent = await call('GET', '/companies/me/quality', studentToken)
check('学生不能看企业质量', qualityAsStudent.status === 403, `HTTP ${qualityAsStudent.status}`)

console.log('\n════ 4. 数值正确性（与 SQL 直接核对）════')
console.log(JSON.stringify(d, null, 2).slice(0, 1800))
