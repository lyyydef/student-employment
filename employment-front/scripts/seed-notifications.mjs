/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次三联调数据准备：用 company1 走一遍「查看简历 + 发起面试邀约」，
 * 为 student1 生成真实通知与面试记录（同时也验证了跨端 WS/事件链路）。
 *
 * 这不是测试替身——调用的是真实接口，产生的数据在批次四（企业端）继续可用。
 */
const BASE = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'

const login = async (u, p) =>
  (
    await (
      await fetch(`${BASE}/auth/login`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username: u, password: p }),
      })
    ).json()
  ).data.accessToken

const req = async (method, path, { token, body } = {}) => {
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
  return { status: res.status, json }
}

const stu = await login('student1', '123456')
const comp = await login('company1', '123456')
console.log('登录 ok：student1 / company1')

/* 1. 找到 student1 投给 company1 的投递 */
const apps = await req('GET', '/company/applications?pageNum=1&pageSize=20', { token: comp })
const list = apps.json?.data?.list ?? []
console.log('company1 收到的投递：', list.map((a) => `#${a.id}(${a.status})`).join(' ') || '（无）')

const target = list.find((a) => a.status === 'SUBMITTED') ?? list[0]
if (!target) {
  console.log('⚠️ 没有可操作的投递，请先让学生投递一个 company1 的职位')
  process.exit(0)
}

/* 2. 查看简历（SUBMITTED → VIEWED + 通知学生） */
if (target.status === 'SUBMITTED') {
  const view = await req('PUT', `/applications/${target.id}/view`, { token: comp })
  console.log(`查看投递 #${target.id} →`, view.status, view.json?.data?.status ?? view.json?.message)
} else {
  console.log(`投递 #${target.id} 已是 ${target.status}，跳过查看`)
}

/* 3. 发起面试邀约（学生收到邀约通知） */
const when = new Date(Date.now() + 2 * 86400000)
const pad = (n) => String(n).padStart(2, '0')
const interviewTime = `${when.getFullYear()}-${pad(when.getMonth() + 1)}-${pad(when.getDate())} 14:00:00`

const already = await req('GET', `/interviews/records/${target.id}`, { token: comp })
const records = already.json?.data ?? []
if (records.length === 0) {
  const invite = await req('POST', `/interviews/${target.id}/invite`, {
    token: comp,
    body: { interviewTime, location: '腾讯会议：123-456-789' },
  })
  console.log(
    `发起邀约 → HTTP ${invite.status}`,
    invite.json?.data
      ? `${invite.json.data.roundName} · ${invite.json.data.statusDesc}`
      : invite.json?.message,
  )
} else {
  console.log(`投递 #${target.id} 已有 ${records.length} 轮面试记录，跳过邀约`)
}

/* 4. 校验学生侧数据 */
const stuNotif = await req('GET', '/notifications?pageNum=1&pageSize=20', { token: stu })
const stuUnread = await req('GET', '/notifications/unread-count', { token: stu })
const stuApps = await req('GET', '/applications?pageNum=1&pageSize=20', { token: stu })

console.log('\n── student1 侧结果 ──')
console.log('投递：', stuApps.json?.data?.list?.map((a) => `#${a.id}:${a.status}`).join(' ') ?? '-')
console.log('通知总数：', stuNotif.json?.data?.total)
console.log('未读数：', stuUnread.json?.data?.unreadCount)
const records2 = await req('GET', `/interviews/records/${target.id}`, { token: stu })
console.log(
  '面试轮次：',
  (records2.json?.data ?? []).map((r) => `${r.roundName}(${r.statusDesc})`).join(' ') || '（无）',
)
