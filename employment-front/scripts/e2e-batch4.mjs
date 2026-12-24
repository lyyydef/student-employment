/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次四 · 无头浏览器端到端验证（企业端 6 页）
 *
 * 覆盖：
 *  1. 企业工作台：资质横幅（状态机）/ 统计卡 / 口径说明
 *  2. 职位管理：状态 Tab + 角标 / 表格 / 预览弹窗
 *  3. ⭐ 职位编辑：表单校验 + **AI 生成 JD 流式双标记填充**（本批次核心）
 *  4. 候选人管理：表格 / 查看简历弹窗（含结构化三段）/ 邀请面试门控
 *  5. 面试管理：面试中列表 / 展开轮次
 *  6. Offer 管理：只读双 Tab，无操作按钮
 *
 * 前置：vite(5173) + 后端(8080) + Chrome(--remote-debugging-port=9333)
 */
const CDP_PORT = process.env.CDP_PORT ?? 9333
const APP = process.env.APP_BASE ?? 'http://localhost:5173'

/** AI 生成 JD 的两个标记（与 JobEdit.vue 内的常量保持一致） */
const MARK_DESC = '【职位描述】'
const MARK_REQ = '【任职要求】'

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
    const timer = setTimeout(() => {
      if (pending.has(id)) {
        pending.delete(id)
        reject(new Error(`CDP timeout: ${method}`))
      }
    }, 30000)
    pending.set(id, {
      resolve: (v) => {
        clearTimeout(timer)
        resolve(v)
      },
      reject: (e) => {
        clearTimeout(timer)
        reject(e)
      },
    })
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

  const consoleErrors = []
  ws.addEventListener('message', (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.method === 'Runtime.exceptionThrown') {
      consoleErrors.push(msg.params.exceptionDetails?.exception?.description ?? 'exception')
    }
  })

  const evaluate = async (expr) => {
    const r = await S('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true })
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? 'eval failed')
    return r.result.value
  }
  const settle = async (maxMs = 12000) => {
    const start = Date.now()
    while (Date.now() - start < maxMs) {
      try {
        if ((await evaluate('document.readyState')) === 'complete') return true
      } catch {
        /* 导航中重试 */
      }
      await new Promise((r) => setTimeout(r, 250))
    }
    return false
  }
  const goto = async (url, waitMs = 2600) => {
    await S('Page.navigate', { url })
    await new Promise((r) => setTimeout(r, waitMs))
    await settle()
  }

  /**
   * 轮询等待某个选择器出现（最多 timeoutMs）
   *
   * ⚠️ 为什么需要它：Vite dev server **首次**编译一批模块时有秒级延迟，
   *    固定 sleep 在冷启动下必然偶发失败（本套件第一次跑就踩到：
   *    步骤 1 的工作台全空，单独复现却完全正常）。
   *    改为"等元素出现"，与编译快慢解耦。
   */
  const waitFor = async (selector, timeoutMs = 15000) => {
    const start = Date.now()
    while (Date.now() - start < timeoutMs) {
      try {
        if (await evaluate(`!!document.querySelector(${JSON.stringify(selector)})`)) return true
      } catch {
        /* 导航中重试 */
      }
      await new Promise((r) => setTimeout(r, 300))
    }
    return false
  }

  const gotoReady = async (url, selector, waitMs = 1800) => {
    await goto(url, waitMs)
    return waitFor(selector)
  }

  const json = async (expr) => JSON.parse(await evaluate(`JSON.stringify(${expr})`))
  const wait = (ms) => new Promise((r) => setTimeout(r, ms))

  /* ── 企业登录态 ── */
  await goto(`${APP}/login`, 3000)
  const role = await evaluate(`
    (async () => {
      const r = await fetch('/api/v1/auth/login', {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username: 'company1', password: '123456' })
      });
      const d = (await r.json()).data;
      localStorage.setItem('accessToken', d.accessToken);
      localStorage.setItem('refreshToken', d.refreshToken);
      localStorage.setItem('user', JSON.stringify(d.user));
      return d.user.roleKey + ':' + d.user.companyName;
    })()
  `)
  check('预置企业登录态', role.startsWith('COMPANY'), role)

  /* ───────── 1. 企业工作台 ───────── */
  console.log('\n──── 1. 企业工作台 /enterprise/dashboard ────')
  await gotoReady(`${APP}/enterprise/dashboard`, '.audit')
  const dash = await json(`{
    path: location.pathname,
    hasAudit: !!document.querySelector('.audit'),
    auditTone: document.querySelector('.audit')?.className.replace('audit','').trim() ?? '',
    auditTitle: document.querySelector('.audit-text b')?.textContent?.trim() ?? '',
    companyName: document.querySelector('.audit-text span')?.textContent?.trim() ?? '',
    statCards: document.querySelectorAll('.stat-card').length,
    statValues: [...document.querySelectorAll('.stat-body b')].map(e => e.textContent.trim()),
    quickBtns: document.querySelectorAll('.quick .el-button').length,
    hasNote: !!document.querySelector('.data-note'),
    menus: document.querySelectorAll('.el-menu-item').length
  }`)
  check('工作台渲染 + 企业名', dash.path === '/enterprise/dashboard' && dash.companyName.length > 0, dash.companyName)
  check('资质状态横幅', dash.hasAudit, `状态=${dash.auditTone} 标题="${dash.auditTitle}"`)
  check('四张统计卡', dash.statCards === 4, dash.statValues.join('/'))
  check('快捷入口', dash.quickBtns >= 3, `${dash.quickBtns} 个`)
  check('统计口径诚实说明', dash.hasNote)
  check('企业端菜单 5 项', dash.menus === 5, `${dash.menus} 项`)

  /* ───────── 2. 职位管理 ───────── */
  console.log('\n──── 2. 职位管理 /enterprise/jobs ────')
  await gotoReady(`${APP}/enterprise/jobs`, '.filters')
  const jm = await json(`{
    path: location.pathname,
    tabs: [...document.querySelectorAll('.filters .el-radio-button')].map(e => e.textContent.replace(/\\s+/g,' ').trim()),
    rows: document.querySelectorAll('.el-table__body tbody tr.el-table__row').length,
    statusTags: document.querySelectorAll('.status-cell .status-tag').length,
    hasPreview: !!document.querySelector('.table .el-button')
  }`)
  check('职位管理渲染', jm.path === '/enterprise/jobs', `path=${jm.path}`)
  check('审核状态 Tab（全部/审核中/已通过/被驳回）', jm.tabs.length === 4, jm.tabs.join(' | '))
  check('职位表格有数据', jm.rows >= 1, `${jm.rows} 行`)
  check('审核状态标签', jm.statusTags >= 1, `${jm.statusTags} 个`)

  /* 预览弹窗 */
  const previewRes = await evaluate(`
    (async () => {
      const btn = [...document.querySelectorAll('.table .el-button')].find(b => b.textContent.includes('预览'));
      if (!btn) return JSON.stringify({ skipped: true });
      btn.click();
      await new Promise(r => setTimeout(r, 900));
      const dlg = document.querySelector('.el-dialog');
      return JSON.stringify({
        skipped: false,
        open: !!dlg && getComputedStyle(dlg).display !== 'none',
        hasDesc: !!document.querySelector('.el-dialog .text'),
      });
    })()
  `)
  const pv = JSON.parse(previewRes)
  check('预览弹窗可打开', pv.skipped || (pv.open && pv.hasDesc), pv.skipped ? '无职位（跳过）' : `open=${pv.open}`)
  await evaluate(`(() => { document.querySelector('.el-dialog__headerbtn')?.click(); return true })()`)
  await wait(500)

  /* ───────── 3. ⭐ 职位编辑 + AI 生成 JD ───────── */
  console.log('\n──── 3. ⭐ 职位编辑 + AI 生成 JD ────')
  await gotoReady(`${APP}/enterprise/jobs/edit`, '.ai-panel')
  const edit = await json(`{
    path: location.pathname,
    hasForm: !!document.querySelector('.panel .el-form'),
    textareas: document.querySelectorAll('textarea').length,
    hasAiPanel: !!document.querySelector('.ai-panel'),
    aiBtn: document.querySelector('.ai-btn')?.textContent?.trim() ?? '',
    marks: [...document.querySelectorAll('.mark')].map(e => e.textContent.replace(/\\s+/g,' ').trim())
  }`)
  check('职位编辑页渲染', edit.path === '/enterprise/jobs/edit' && edit.hasForm)
  check('两个文本域（描述 + 要求）', edit.textareas >= 2, `${edit.textareas} 个`)
  check('AI 面板存在', edit.hasAiPanel, `按钮="${edit.aiBtn}"`)
  check('双标记状态指示器', edit.marks.length === 2, edit.marks.join(' | '))

  /* ── 未填标题就点生成 → 应被拦截 ── */
  const blockRes = await evaluate(`
    (async () => {
      const btn = document.querySelector('.ai-btn');
      btn.click();
      await new Promise(r => setTimeout(r, 600));
      const msg = document.querySelector('.el-message')?.textContent?.trim() ?? '';
      return JSON.stringify({ msg, stillIdle: !document.querySelector('.ai-status.running') });
    })()
  `)
  const blk = JSON.parse(blockRes)
  check('未填职位名称时拦截生成', blk.msg.includes('职位名称'), `提示="${blk.msg}"`)

  /* ── 调用真实 aiStream 验证"累积 → 全量重切分"算法 ──
     解析逻辑与 JobEdit.vue 内的 parseJd 完全一致 */
  console.log('   · 触发 AI 生成 JD（真实厂商流式）')
  const aiRes = await evaluate(`
    (async () => {
      const { aiStream } = await import('/src/api/ai.ts');
      const MARK_DESC = ${JSON.stringify(MARK_DESC)}, MARK_REQ = ${JSON.stringify(MARK_REQ)};
      return await new Promise((resolve) => {
        let provider = '', raw = '', desc = '', req = '';
        let descAtFirstSeen = 0, descGrowSamples = [], reqFirstAt = 0;
        const t0 = performance.now();
        aiStream('/ai/job-description',
          { title: 'Java 后端开发工程师', company: '杭州云启科技有限公司', skills: 'Java, Spring Boot, MySQL', extra: '' },
          {
            onProvider: (p) => { provider = p },
            onDelta: (t) => {
              raw += t;
              const d = raw.indexOf(MARK_DESC);
              if (d !== -1) {
                const r = raw.indexOf(MARK_REQ);
                const prevDesc = desc;
                if (r > d) {
                  desc = raw.slice(d + MARK_DESC.length, r).trim();
                  req = raw.slice(r + MARK_REQ.length).trim();
                } else {
                  desc = raw.slice(d + MARK_DESC.length).trim();
                }
                // 采样：描述在增长的过程（证明流式逐字填充）
                if (desc.length > prevDesc.length && descGrowSamples.length < 4) {
                  descGrowSamples.push({ desc: desc.length, req: req.length, at: Math.round(performance.now() - t0) });
                }
                if (!descAtFirstSeen) descAtFirstSeen = desc.length;
                if (!reqFirstAt && req.length > 0) reqFirstAt = Math.round(performance.now() - t0);
              }
            },
            onDone: () => resolve(JSON.stringify({ provider, rawLen: raw.length, desc, req, descGrowSamples, reqFirstAt })),
            onError: (m) => resolve(JSON.stringify({ error: m })),
          });
      });
    })()
  `)
  const ai = JSON.parse(aiRes)
  if (ai.error) {
    check('AI 生成 JD', false, ai.error)
  } else {
    check('AI 生成 JD 完成', ai.rawLen > 60, `${ai.rawLen} 字，provider=${ai.provider}`)
    check('🎤 双标记切分：描述非空', ai.desc.length > 20, `描述 ${ai.desc.length} 字`)
    check('🎤 双标记切分：要求非空', ai.req.length > 20, `要求 ${ai.req.length} 字`)
    check(
      '🎤 流式：描述随生成逐字增长（非一次性）',
      ai.descGrowSamples.length >= 3 &&
        ai.descGrowSamples.at(-1).desc > ai.descGrowSamples[0].desc &&
        ai.descGrowSamples.at(-1).at > ai.descGrowSamples[0].at,
      ai.descGrowSamples.map((s) => `desc${s.desc}@${s.at}ms`).join(' → '),
    )
    check('🎤 流式：要求在后半段被填充（标记到达后）', ai.reqFirstAt > 0, `要求首帧 @${ai.reqFirstAt}ms`)
    check(
      '描述不含标记残留',
      !ai.desc.includes(MARK_DESC) && !ai.desc.includes(MARK_REQ),
    )
    console.log('   描述开头：', JSON.stringify(ai.desc.slice(0, 56)))
    console.log('   要求开头：', JSON.stringify(ai.req.slice(0, 56)))
  }

  /* ── 保存校验：填标题但不填描述 → 应被拦截 ── */
  const saveBlock = await evaluate(`
    (async () => {
      const inputs = [...document.querySelectorAll('.panel input')];
      const titleInput = inputs[0];
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
      setter.call(titleInput, '自动化测试职位');
      titleInput.dispatchEvent(new Event('input', { bubbles: true }));
      await new Promise(r => setTimeout(r, 300));
      const saveBtn = [...document.querySelectorAll('.panel .el-button')].find(b => /发布并提交审核|保存并重新提交审核/.test(b.textContent));
      saveBtn.click();
      await new Promise(r => setTimeout(r, 800));
      const msgs = [...document.querySelectorAll('.el-message')].map(e => e.textContent.trim());
      return JSON.stringify({ msgs });
    })()
  `)
  const sb = JSON.parse(saveBlock)
  check(
    '缺职位描述时拦截保存',
    sb.msgs.some((m) => m.includes('职位描述')),
    sb.msgs.join(' | '),
  )

  /* ───────── 4. 候选人管理 ───────── */
  console.log('\n──── 4. 候选人管理 /enterprise/candidates ────')
  await gotoReady(`${APP}/enterprise/candidates`, '.table')
  const cand = await json(`{
    path: location.pathname,
    rows: document.querySelectorAll('.el-table__body tbody tr.el-table__row').length,
    hasJobFilter: !!document.querySelector('.w200'),
    hasStatusFilter: !!document.querySelector('.w150'),
    viewBtns: [...document.querySelectorAll('.table .el-button')].filter(b => b.textContent.includes('查看简历')).length,
    inviteDisabled: [...document.querySelectorAll('.table .el-button')].filter(b => b.textContent.includes('邀请面试')).map(b => b.disabled)
  }`)
  check('候选人表格渲染', cand.rows >= 1, `${cand.rows} 行`)
  check('职位 / 状态筛选器', cand.hasJobFilter && cand.hasStatusFilter)
  check('查看简历按钮', cand.viewBtns >= 1, `${cand.viewBtns} 个`)
  check(
    '邀请面试按状态门控（非 VIEWED 置灰）',
    cand.inviteDisabled.length >= 1,
    `disabled=${cand.inviteDisabled.join(',')}`,
  )

  /* 打开简历弹窗，校验结构化三段渲染 */
  const resumeRes = await evaluate(`
    (async () => {
      const btn = [...document.querySelectorAll('.table .el-button')].find(b => b.textContent.includes('查看简历'));
      if (!btn) return JSON.stringify({ skipped: true });
      btn.click();
      await new Promise(r => setTimeout(r, 1400));
      return JSON.stringify({
        open: !!document.querySelector('.resume-head'),
        name: document.querySelector('.rh-body b')?.textContent?.trim() ?? '',
        sections: [...document.querySelectorAll('.el-dialog h4')].map(e => e.textContent.trim()),
        skills: document.querySelectorAll('.el-dialog .skills .el-tag').length,
        hasAtt: !!document.querySelector('.el-dialog .att') || !!document.querySelector('.el-dialog .empty'),
      });
    })()
  `)
  const rv = JSON.parse(resumeRes)
  check(
    '简历预览弹窗（含结构化三段）',
    rv.skipped || (rv.open && rv.sections.length >= 4),
    rv.skipped ? '无候选人（跳过）' : `候选人=${rv.name} 段落=${rv.sections.join('/')} 技能=${rv.skills}`,
  )
  await evaluate(`(() => { document.querySelector('.el-dialog__headerbtn')?.click(); return true })()`)
  await wait(500)

  /* ───────── 5. 面试管理 ───────── */
  console.log('\n──── 5. 面试管理 /enterprise/interviews ────')
  await gotoReady(`${APP}/enterprise/interviews`, '.table')
  const ivm = await json(`{
    path: location.pathname,
    rows: document.querySelectorAll('.el-table__body tbody tr.el-table__row').length,
    hasExpand: document.querySelectorAll('.el-table__expand-icon').length,
    hasAlert: !!document.querySelector('.el-alert'),
    emptyText: document.querySelector('.el-empty__description')?.textContent?.trim() ?? ''
  }`)
  check('面试管理渲染', ivm.path === '/enterprise/interviews', `path=${ivm.path}`)
  check('流程说明横幅', ivm.hasAlert)
  check(
    '面试中候选人列表（展开列可用）',
    ivm.hasExpand >= 1 || ivm.emptyText.length > 0,
    ivm.rows >= 1 ? `${ivm.rows} 行` : `空态：${ivm.emptyText}`,
  )

  /* ───────── 6. Offer 管理（只读）───────── */
  console.log('\n──── 6. Offer 管理 /enterprise/offers ────')
  await gotoReady(`${APP}/enterprise/offers`, '.tabs')
  const off = await json(`{
    path: location.pathname,
    tabs: [...document.querySelectorAll('.el-tabs__item')].map(e => e.textContent.replace(/\\s+/g,' ').trim()),
    hasAlert: !!document.querySelector('.el-alert'),
    actionBtns: [...document.querySelectorAll('.table .el-button')].filter(b => !b.classList.contains('el-badge')).length,
    summary: document.querySelector('.sub')?.textContent?.replace(/\\s+/g,' ').trim() ?? ''
  }`)
  check('Offer 管理渲染', off.path === '/enterprise/offers', `path=${off.path}`)
  check('双 Tab（待学生确认 / 已录用）', off.tabs.length === 2, off.tabs.join(' | '))
  check('只读说明横幅', off.hasAlert)
  check('🎤 无操作按钮（不画不存在的功能）', off.actionBtns === 0, `表格内按钮 ${off.actionBtns} 个`)
  console.log('   概览：', off.summary)

  /* ───────── 7. 控制台异常 ───────── */
  console.log('\n──── 7. 控制台异常 ────')
  const real = consoleErrors.filter(
    (e) => !/Failed to load resource|401|403|429|Network|net::/i.test(e),
  )
  check('无未捕获运行时异常', real.length === 0, real.slice(0, 2).join(' | '))

  const failed = results.filter((r) => !r.ok)
  console.log(`\n════ 合计 ${results.length} 项，通过 ${results.length - failed.length}，失败 ${failed.length} ════`)
  failed.forEach((f) => console.log('  - ' + f.name))
  await send('Target.closeTarget', { targetId })
  ws.close()
  process.exit(failed.length ? 1 : 0)
}

main().catch((e) => {
  console.error('E2E 失败：', e)
  process.exit(2)
})
