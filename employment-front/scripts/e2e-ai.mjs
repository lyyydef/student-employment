/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次二 · 浏览器内 AI 流式端到端验证
 *
 * 直接调用前端真实的 src/api/ai.ts（不是 fetch 复刻），验证：
 *  1. 手写 SSE 解析器能拿到 provider 首帧 + 逐字 delta + [DONE] 收尾
 *  2. AbortController 能中止生成（"停止生成"按钮的底层能力）
 *  3. 业务错误体（403/400）能按 Content-Type 识别并透出后端 message
 *
 * 前置：vite(5173) + 后端(8080) 在线；Chrome 以 --remote-debugging-port=9333 启动
 */
const CDP_PORT = process.env.CDP_PORT ?? 9333
const APP = process.env.APP_BASE ?? 'http://localhost:5173'

let seq = 0
const pending = new Map()
let ws
const results = []
const check = (name, ok, extra = '') => {
  results.push({ name, ok })
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
}
const send = (method, params = {}, sessionId) => {
  const id = ++seq
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params, ...(sessionId ? { sessionId } : {}) }))
  })
}

async function main() {
  const version = await (await fetch(`http://127.0.0.1:${CDP_PORT}/json/version`)).json()
  ws = new WebSocket(version.webSocketDebuggerUrl)
  await new Promise((res, rej) => {
    ws.onopen = res
    ws.onerror = rej
  })
  ws.onmessage = (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.id && pending.has(msg.id)) {
      const { resolve, reject } = pending.get(msg.id)
      pending.delete(msg.id)
      msg.error ? reject(new Error(JSON.stringify(msg.error))) : resolve(msg.result)
    }
  }
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' })
  const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true })
  const S = (m, p) => send(m, p, sessionId)
  await S('Page.enable')
  await S('Runtime.enable')

  const evaluate = async (expr) => {
    const r = await S('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true })
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? 'eval failed')
    return r.result.value
  }

  // 先打开应用（让模块解析器可用），再预置登录态
  await S('Page.navigate', { url: `${APP}/login` })
  await new Promise((r) => setTimeout(r, 3000))

  console.log('\n──── 预置登录态（student1 / company1）────')
  const prep = await evaluate(`
    (async () => {
      const grab = async (u, p) => {
        const r = await fetch('/api/v1/auth/login', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ username: u, password: p })
        });
        return (await r.json()).data;
      };
      const stu = await grab('student1', '123456');
      const comp = await grab('company1', '123456');
      window.__tokens = { stu: stu.accessToken, comp: comp.accessToken };
      localStorage.setItem('accessToken', stu.accessToken);
      localStorage.setItem('refreshToken', stu.refreshToken);
      localStorage.setItem('user', JSON.stringify(stu.user));
      return 'ok';
    })()
  `)
  check('预置双角色 token', prep === 'ok')

  /* ───────── 1. /ai/chat 流式 ───────── */
  console.log('\n──── 1. aiStream("/ai/chat") 真实流式 ────')
  const chat = await evaluate(`
    (async () => {
      const { aiStream } = await import('/src/api/ai.ts');
      return await new Promise((resolve) => {
        let provider = '', text = '', done = false, err = null, firstDeltaAt = 0;
        const t0 = performance.now();
        aiStream('/ai/chat',
          { messages: [{ role: 'user', content: '用一句话说明平台投递规则' }] },
          {
            onProvider: (p) => { provider = p },
            onDelta: (t) => { if (!firstDeltaAt) firstDeltaAt = performance.now() - t0; text += t },
            onDone: () => { done = true },
            onError: (m) => { err = m },
          },
        ).then(() => resolve(JSON.stringify({
          provider, done, err,
          len: text.length,
          firstDeltaAt: Math.round(firstDeltaAt),
          head: text.slice(0, 50),
        })));
      });
    })()
  `)
  const c = JSON.parse(chat)
  check('拿到 provider 首帧', !!c.provider, `provider=${c.provider}`)
  check('收到 [DONE] 正常收尾', c.done === true)
  check('逐字增量累积成功', c.len > 20, `${c.len} 字，首字延迟 ${c.firstDeltaAt}ms`)
  check('无错误回调', !c.err, c.err ?? '')
  console.log('   输出前 50 字：', JSON.stringify(c.head))

  /* ───────── 2. 简历诊断流式 ───────── */
  console.log('\n──── 2. aiStream("/ai/resume/diagnosis") ────')
  const diag = await evaluate(`
    (async () => {
      const { aiStream } = await import('/src/api/ai.ts');
      return await new Promise((resolve) => {
        let provider = '', text = '', done = false, err = null;
        aiStream('/ai/resume/diagnosis', {}, {
          onProvider: (p) => { provider = p },
          onDelta: (t) => { text += t },
          onDone: () => { done = true },
          onError: (m) => { err = m },
        }).then(() => resolve(JSON.stringify({ provider, done, err, len: text.length, head: text.slice(0, 60) })));
      });
    })()
  `)
  const d = JSON.parse(diag)
  check('诊断流完成', d.done === true && d.len > 50, `${d.len} 字，provider=${d.provider}`)
  check('诊断内容含报告结构', /【总体评价】|【待改进】|亮点/.test(d.head + d.len), JSON.stringify(d.head))

  /* ───────── 3. AbortController 中止 ───────── */
  console.log('\n──── 3. 中止生成（AbortController）────')
  const abort = await evaluate(`
    (async () => {
      const { aiStream } = await import('/src/api/ai.ts');
      const ctrl = new AbortController();
      let text = '', err = null, done = false;
      const p = aiStream('/ai/chat',
        { messages: [{ role: 'user', content: '请写一段很长的文字' }] },
        { onDelta: (t) => { text += t }, onDone: () => { done = true }, onError: (m) => { err = m } },
        ctrl.signal,
      );
      await new Promise((r) => setTimeout(r, 700));
      const lenAtAbort = text.length;
      ctrl.abort();
      await p;
      await new Promise((r) => setTimeout(r, 400));
      return JSON.stringify({ lenAtAbort, lenFinal: text.length, err, done });
    })()
  `)
  const a = JSON.parse(abort)
  check('中止后输出停止增长', a.lenFinal - a.lenAtAbort <= 3, `中止时 ${a.lenAtAbort} → 最终 ${a.lenFinal}`)
  check('中止不触发 error 回调', !a.err, a.err ?? '')

  /* ───────── 4. 业务错误体识别（403 角色不足）───────── */
  console.log('\n──── 4. 错误体识别：企业 token 调简历诊断（应 403）────')
  const forbidden = await evaluate(`
    (async () => {
      const { aiStream } = await import('/src/api/ai.ts');
      localStorage.setItem('accessToken', window.__tokens.comp);
      return await new Promise((resolve) => {
        let err = null, done = false;
        aiStream('/ai/resume/diagnosis', {}, {
          onError: (m) => { err = m },
          onDone: () => { done = true },
        }).then(() => {
          localStorage.setItem('accessToken', window.__tokens.stu);
          resolve(JSON.stringify({ err, done }));
        });
      });
    })()
  `)
  const f = JSON.parse(forbidden)
  check('403 被识别为错误并透出后端文案', !!f.err && f.err.includes('无权'), `err="${f.err}"`)
  check('403 不会被误判为正常结束', f.done === false)

  /* ───────── 5. 空对话 400（AI 模块自持错误）───────── */
  console.log('\n──── 5. 空对话（应 400 + 文案）────')
  const empty = await evaluate(`
    (async () => {
      const { aiStream } = await import('/src/api/ai.ts');
      return await new Promise((resolve) => {
        let err = null;
        aiStream('/ai/chat', { messages: [] }, { onError: (m) => { err = m } })
          .then(() => resolve(JSON.stringify({ err })));
      });
    })()
  `)
  const e = JSON.parse(empty)
  check('400 透出"对话内容不能为空"', e.err === '对话内容不能为空', `err="${e.err}"`)

  const failed = results.filter((r) => !r.ok)
  console.log(`\n════ 合计 ${results.length} 项，通过 ${results.length - failed.length}，失败 ${failed.length} ════`)
  failed.forEach((x) => console.log('  - ' + x.name))
  await send('Target.closeTarget', { targetId })
  ws.close()
  process.exit(failed.length ? 1 : 0)
}

main().catch((e) => {
  console.error('AI E2E 失败：', e)
  process.exit(2)
})
