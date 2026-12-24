/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/** 一次性核验：refresh 是否真的"轮换"了 token（决定前端单飞刷新的必要性论述） */
const BASE = 'http://localhost:5173/api/v1'

const post = async (path, body, token) =>
  (
    await fetch(`${BASE}${path}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
      body: JSON.stringify(body),
    })
  ).json()

const login = await post('/auth/login', { username: 'student1', password: '123456' })
const { accessToken, refreshToken } = login.data
console.log('access 长度 =', accessToken.length, '| 指纹 =', accessToken.slice(-12))
console.log('refresh 长度 =', refreshToken.length, '| 指纹 =', refreshToken.slice(-12))

// 解码 payload（不验签，仅看声明）
const payload = (t) => JSON.parse(Buffer.from(t.split('.')[1], 'base64url').toString('utf8'))
console.log('refresh payload =', JSON.stringify(payload(refreshToken)))

const r1 = await post('/auth/refresh', { refreshToken })
console.log('\n--- 第 1 次 refresh ---')
console.log('code =', r1.code)
console.log('access  相同? ', r1.data.accessToken === accessToken, '| 指纹 =', r1.data.accessToken.slice(-12))
console.log('refresh 相同? ', r1.data.refreshToken === refreshToken, '| 指纹 =', r1.data.refreshToken.slice(-12))

// 同一秒内再刷一次，对比是否幂等
const r2 = await post('/auth/refresh', { refreshToken })
console.log('\n--- 第 2 次 refresh（同一秒内）---')
console.log('code =', r2.code)
console.log('与第 1 次 access 相同? ', r2.data.accessToken === r1.data.accessToken)
console.log('与第 1 次 refresh 相同?', r2.data.refreshToken === r1.data.refreshToken)

// 旧 refreshToken 是否已失效？
const r3 = await post('/auth/refresh', { refreshToken })
console.log('\n--- 用最初的 refreshToken 再刷一次（验证是否被作废）---')
console.log('code =', r3.code, '| message =', r3.message)
