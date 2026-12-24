/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次 1.5 · AI 网关联调冒烟（一次性验证工具）
 *
 * 验证：
 *  1. GET /admin/ai/provider → mode + available（未配 Key 时 DEEPSEEK/MIMO=false）
 *  2. SSE 帧协议：首帧 {"provider":...} → {"delta":...} 逐字 → [DONE]
 *  3. 角色边界：企业 token 调 /ai/resume/diagnosis → 403
 *  4. 简历兜底：空简历时 → 400 引导文案（且是 JSON 体 + 正确 HTTP 状态码）
 *  5. 限流：每用户 10 次/分钟
 *  6. 热切换：PUT mode=MOCK 立即生效
 *  7. 认证未适配检查：确认不是 400「AI 模块认证主体未适配」
 *
 * 运行：node scripts/ai-smoke.mjs
 */
const BASE = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'

const log = (...a) => console.log(...a)

async function json(method, path, { body, token } = {}) {
  const res = await fetch(`${BASE}${path}`, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  })
  const text = await res.text()
  let parsed = null
  try {
    parsed = JSON.parse(text)
  } catch {
    /* 非 JSON */
  }
  return { status: res.status, json: parsed, text }
}

/**
 * 读取一个 SSE 流并逐帧解析
 * 实现说明：用 res.text() **完整读完**再解析，而不是"读够 N 帧就 cancel"——
 * 在 Node 的 undici 下对未读完的响应调用 reader.cancel() 会异步抛
 * BodyTimeoutError 且无法被 try/catch 捕获，直接把进程打挂。
 * Mock 逐字 30ms 一轮约 1.5s，完整读完的成本可以接受。
 */
async function readSse(path, { body, token, timeoutMs = 120000 } = {}) {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  try {
    const res = await fetch(`${BASE}${path}`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify(body ?? {}),
      signal: controller.signal,
    })
    const httpStatus = res.status
    const contentType = res.headers.get('content-type') ?? ''
    const raw = await res.text()

    if (contentType.includes('application/json')) {
      let errorBody = null
      try {
        errorBody = JSON.parse(raw)
      } catch {
        /* 保持 null */
      }
      return { httpStatus, contentType, frames: [], errorBody, raw }
    }

    const frames = []
    for (const frame of raw.split('\n\n')) {
      let event = 'message'
      const dataLines = []
      for (const line of frame.split('\n')) {
        if (line.startsWith('event:')) event = line.slice(6).trim()
        else if (line.startsWith('data:')) dataLines.push(line.slice(5).trim())
      }
      const data = dataLines.join('\n')
      if (data) frames.push({ event, data })
    }
    return { httpStatus, contentType, frames, errorBody: null, raw }
  } finally {
    clearTimeout(timer)
  }
}

function summarize(frames) {
  const provider = frames.find((f) => f.data.includes('"provider"'))
  const deltas = frames.filter((f) => f.data.includes('"delta"'))
  const done = frames.some((f) => f.data === '[DONE]')
  const err = frames.find((f) => f.event === 'error')
  let providerName = ''
  if (provider) {
    try {
      providerName = JSON.parse(provider.data).provider
    } catch {
      /* ignore */
    }
  }
  const text = deltas
    .map((d) => {
      try {
        return JSON.parse(d.data).delta
      } catch {
        return ''
      }
    })
    .join('')
  return { providerName, deltaCount: deltas.length, done, err, text }
}

/* ══════════════════════════════════════════════════════ */
log('\n=== 0. 登录三个角色 ===')
const stu = await json('POST', '/auth/login', { body: { username: 'student1', password: '123456' } })
const comp = await json('POST', '/auth/login', { body: { username: 'company1', password: '123456' } })
const admin = await json('POST', '/auth/login', { body: { username: 'admin', password: '123456' } })
const stuToken = stu.json?.data?.accessToken
const compToken = comp.json?.data?.accessToken
const adminToken = admin.json?.data?.accessToken
log('student1 =', stu.status, '| company1 =', comp.status, '| admin =', admin.status)

/* ── 1. 网关状态 ── */
log('\n=== 1. GET /admin/ai/provider ===')
const prov = await json('GET', '/admin/ai/provider', { token: adminToken })
log('HTTP', prov.status, '| body =', JSON.stringify(prov.json))

/* ── 1b. 非管理员访问 ── */
const provForbidden = await json('GET', '/admin/ai/provider', { token: stuToken })
log('学生访问 → HTTP', provForbidden.status)

/* ── 2. 求职助手（三端通用）SSE ── */
log('\n=== 2. POST /ai/chat（求职助手）SSE 帧协议 ===')
const chat = await readSse('/ai/chat', {
  token: stuToken,
  body: { messages: [{ role: 'user', content: '你好，平台怎么投递？' }] },
})
const chatSum = summarize(chat.frames)
log('HTTP', chat.httpStatus, '| Content-Type =', chat.contentType)
log('首帧 provider =', JSON.stringify(chatSum.providerName))
log('delta 帧总数 =', chatSum.deltaCount)
log('收到 [DONE] 结束帧 =', chatSum.done)
log('全文 =', JSON.stringify(chatSum.text))
log('帧样例：', chat.frames.slice(0, 4).map((f) => f.data).join(' | '))
log('末帧：', chat.frames.at(-1)?.data)

/* ── 3. 简历诊断（学生）── */
log('\n=== 3. POST /ai/resume/diagnosis（学生）===')
const diag = await readSse('/ai/resume/diagnosis', { token: stuToken, body: {} })
const diagSum = summarize(diag.frames)
log('HTTP', diag.httpStatus, '| Content-Type =', diag.contentType)
if (diag.errorBody) {
  log('❌ 返回 JSON 错误体：', JSON.stringify(diag.errorBody))
} else {
  log('provider =', JSON.stringify(diagSum.providerName), '| delta 数 =', diagSum.deltaCount)
  log('文本片段 =', JSON.stringify(diagSum.text.slice(0, 60)))
}

/* ── 4. 角色边界：企业调简历诊断 ── */
log('\n=== 4. 企业 token 调 /ai/resume/diagnosis（应 403）===')
const diagForbidden = await readSse('/ai/resume/diagnosis', { token: compToken, body: {} })
log('HTTP', diagForbidden.httpStatus, '| Content-Type =', diagForbidden.contentType)
log('body =', JSON.stringify(diagForbidden.errorBody ?? diagForbidden.frames.slice(0, 2)))

/* ── 5. 学生调 JD 生成（应 403）── */
log('\n=== 5. 学生 token 调 /ai/job-description（应 403）===')
const jdForbidden = await readSse('/ai/job-description', {
  token: stuToken,
  body: { title: 'Java 开发' },
})
log('HTTP', jdForbidden.httpStatus, '| body =', JSON.stringify(jdForbidden.errorBody))

/* ── 6. 缺参：JD 无标题 ── */
log('\n=== 6. 企业调 JD 生成但不传标题（应 400）===')
const jdNoTitle = await readSse('/ai/job-description', { token: compToken, body: {} })
log('HTTP', jdNoTitle.httpStatus, '| body =', JSON.stringify(jdNoTitle.errorBody))

/* ── 7. JD 生成正常（企业）── */
log('\n=== 7. POST /ai/job-description（企业，正常）===')
const jd = await readSse('/ai/job-description', {
  token: compToken,
  body: { title: '前端开发工程师', company: '杭州云启科技有限公司', skills: 'Vue3, TypeScript', extra: '' },
})
const jdSum = summarize(jd.frames)
log('HTTP', jd.httpStatus, '| provider =', JSON.stringify(jdSum.providerName), '| delta 数 =', jdSum.deltaCount)
log('双标记解析验证：【职位描述】出现 =', jdSum.text.includes('【职位描述】'), '| 【任职要求】出现 =', jdSum.text.includes('【任职要求】'))
log('全文 =', JSON.stringify(jdSum.text))

/* ── 8. 未登录 ── */
log('\n=== 8. 未登录调 /ai/chat（应 401）===')
const noAuth = await readSse('/ai/chat', { body: { messages: [{ role: 'user', content: 'hi' }] } })
log('HTTP', noAuth.httpStatus, '| body =', JSON.stringify(noAuth.errorBody))

/* ── 9. 空对话 ── */
log('\n=== 9. 空对话 /ai/chat（应 400）===')
const emptyChat = await readSse('/ai/chat', { token: stuToken, body: { messages: [] } })
log('HTTP', emptyChat.httpStatus, '| body =', JSON.stringify(emptyChat.errorBody))

/* ── 10. 热切换 ── */
log('\n=== 10. PUT /admin/ai/provider 热切换 ===')
const sw = await json('PUT', '/admin/ai/provider', { token: adminToken, body: { mode: 'MOCK' } })
log('切 MOCK → HTTP', sw.status, '| body =', JSON.stringify(sw.json))
const afterSwitch = await json('GET', '/admin/ai/provider', { token: adminToken })
log('复核 mode =', afterSwitch.json?.mode)

/* 🎤 跨端联动实测：管理端切了模式，**学生端下一次调用立即变化**（无需重启/刷新） */
log('\n=== 10b. 热切换跨端联动（管理端切 MOCK → 学生端诊断徽章应变 MOCK）===')
const afterMock = await readSse('/ai/resume/diagnosis', { token: stuToken, body: {} })
const mockProvider = summarize(afterMock.frames).providerName
log('学生端诊断 provider =', JSON.stringify(mockProvider))
log(
  mockProvider === 'MOCK'
    ? '✅ 热切换即时生效（跨端联动成立）'
    : '⚠️ 切换后学生端 provider 仍为 ' + mockProvider,
)

const backAuto = await json('PUT', '/admin/ai/provider', { token: adminToken, body: { mode: 'AUTO' } })
log('切回 AUTO → HTTP', backAuto.status)
const afterAuto = await readSse('/ai/resume/diagnosis', { token: stuToken, body: {} })
const autoProvider = summarize(afterAuto.frames).providerName
log('切回 AUTO 后学生端 provider =', JSON.stringify(autoProvider))
log(
  autoProvider === 'DEEPSEEK'
    ? '✅ 切回 AUTO 后恢复到真实厂商'
    : `ℹ️ 当前为 ${autoProvider}（若 DeepSeek Key 无效则会降级到 MIMO/MOCK，属预期容灾）`,
)

const badMode = await json('PUT', '/admin/ai/provider', { token: adminToken, body: { mode: 'GPT5' } })
log('非法 mode → HTTP', badMode.status, '| body =', JSON.stringify(badMode.json))

/* ── 11. 每用户限流（10 次/分钟）──
   用 company1 的额度做实验：它此前已消耗 2 次
   （步骤 6 的无标题请求也被计费，因为限流在校验之前），
   因此 12 连发里应恰好有 8 次通过、4 次被 429 拦下。
   student1 的额度已被步骤 2/3/9 消耗，不适合做这个断言。 */
log('\n=== 11. 每用户限流：company1 连续 12 次 /ai/chat ===')
let limited = 0
let passed = 0
for (let i = 1; i <= 12; i++) {
  const r = await json('POST', '/ai/chat', {
    token: compToken,
    body: { messages: [{ role: 'user', content: `测试 ${i}` }] },
  })
  if (r.json) {
    limited++
    if (limited <= 2) log(`  第 ${i} 次 → HTTP ${r.status} code=${r.json.code} msg=${r.json.message}`)
  } else {
    passed++
  }
}
log(`结果：通过 ${passed} 次，被限流 ${limited} 次（预期 8 / 4）`)
log(
  passed === 8 && limited === 4 && limited > 0
    ? '✅ 每用户限流生效且额度精确（10 次/分钟）'
    : '⚠️ 额度与预期不符，请核对',
)

log('\n=== DONE ===')
