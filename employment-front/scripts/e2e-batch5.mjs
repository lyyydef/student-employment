/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次五 · 无头浏览器端到端验证（管理端 5 页）
 *
 * 覆盖：
 *  1. 数据看板：6 张数字卡 + 5 张 ECharts 图（canvas 实际渲染）+ 口径说明
 *  2. 企业审核：状态 Tab / 角标 / PENDING 才可决策 / 驳回理由必填
 *  3. 职位审核：同上 + 预览弹窗原文
 *  4. 用户管理：防自锁（管理员行禁用）/ 后端 400 兜底
 *  5. 系统设置：AI 四态热切换 + 可用性灰显 + 公告发布
 *  6. 切走再切回看板：图表重渲染无报错（对应"dispose 生命周期"自检项）
 *
 * 前置：vite(5173) + 后端(8080) + Chrome(--remote-debugging-port=9333)
 */
const CDP_PORT = process.env.CDP_PORT ?? 9333
const APP = process.env.APP_BASE ?? 'http://localhost:5173'
const API = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'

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
    if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
      consoleErrors.push(msg.params.args.map((a) => a.value ?? a.description ?? '').join(' '))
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
        /* 导航中 */
      }
      await new Promise((r) => setTimeout(r, 250))
    }
    return false
  }
  const goto = async (url, waitMs = 2200) => {
    await S('Page.navigate', { url })
    await new Promise((r) => setTimeout(r, waitMs))
    await settle()
  }
  const waitFor = async (selector, timeoutMs = 15000) => {
    const start = Date.now()
    while (Date.now() - start < timeoutMs) {
      try {
        if (await evaluate(`!!document.querySelector(${JSON.stringify(selector)})`)) return true
      } catch {
        /* 重试 */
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

  /* ── 管理员登录态 ── */
  await goto(`${APP}/login`, 3000)
  const role = await evaluate(`
    (async () => {
      const r = await fetch('/api/v1/auth/login', {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username: 'admin', password: '123456' })
      });
      const d = (await r.json()).data;
      localStorage.setItem('accessToken', d.accessToken);
      localStorage.setItem('refreshToken', d.refreshToken);
      localStorage.setItem('user', JSON.stringify(d.user));
      return d.user.roleKey;
    })()
  `)
  check('预置管理员登录态', role === 'ADMIN', `role=${role}`)

  /* ───────── 1. 数据看板 ───────── */
  console.log('\n──── 1. 数据看板 /admin/dashboard ────')
  await gotoReady(`${APP}/admin/dashboard`, '.num-card')
  // 图表数据是异步拉的，等 canvas 出来（最多 10s）
  await waitFor('.chart canvas', 12000)
  const dash = await json(`{
    path: location.pathname,
    numCards: document.querySelectorAll('.num-card').length,
    numValues: [...document.querySelectorAll('.num-card b')].map(e => e.textContent.trim()),
    chartCards: document.querySelectorAll('.chart-card').length,
    canvases: document.querySelectorAll('.chart canvas').length,
    hasRateBar: !!document.querySelector('.rate-bar'),
    rateValue: document.querySelector('.rate-bar .rb-value')?.textContent?.trim() ?? '',
    hasTips: !!document.querySelector('.tips-card'),
    menus: document.querySelectorAll('.el-menu-item').length,
    hasBell: !!document.querySelector('.bell')
  }`)
  check('看板渲染', dash.path === '/admin/dashboard', `path=${dash.path}`)
  check('6 张数字卡', dash.numCards === 6, dash.numValues.join('/'))
  check('5 张图表卡片', dash.chartCards === 5, `${dash.chartCards} 张`)
  check('🎤 ECharts canvas 实际渲染', dash.canvases >= 5, `${dash.canvases} 个 canvas`)
  check('就业率总览条', dash.hasRateBar, `整体就业率=${dash.rateValue}`)
  check('指标口径说明卡', dash.hasTips)
  check('🎤 管理端无通知铃铛（按角色裁剪）', dash.hasBell === false)

  /* 图表真的画出了内容（canvas 非空白） */
  const canvasPainted = await evaluate(`
    (() => {
      const canvases = [...document.querySelectorAll('.chart canvas')];
      if (!canvases.length) return 0;
      // 取第一个 canvas，检查是否有非透明像素（说明确实绘制了）
      let painted = 0;
      for (const c of canvases.slice(0, 5)) {
        try {
          const ctx = c.getContext('2d');
          const w = c.width, h = c.height;
          if (!w || !h) continue;
          const data = ctx.getImageData(0, 0, Math.min(w, 200), Math.min(h, 200)).data;
          for (let i = 3; i < data.length; i += 4) {
            if (data[i] !== 0) { painted++; break; }
          }
        } catch (e) { /* 跨域等忽略 */ }
      }
      return painted;
    })()
  `)
  check('🎤 图表已实际绘制（非空白 canvas）', canvasPainted >= 3, `${canvasPainted}/5 张有像素`)

  /* 切走再切回：图表应正常重渲染、无报错 */
  console.log('   · 切换页面往返（验证 dispose 生命周期）')
  const errorsBefore = consoleErrors.length
  await gotoReady(`${APP}/admin/users`, '.table')
  await gotoReady(`${APP}/admin/dashboard`, '.num-card')
  await waitFor('.chart canvas', 10000)
  const backAgain = await json(`{
    canvases: document.querySelectorAll('.chart canvas').length,
    chartCards: document.querySelectorAll('.chart-card').length
  }`)
  const newErrors = consoleErrors.slice(errorsBefore)
  check(
    '切走再切回图表正常重渲染',
    backAgain.canvases >= 5 && backAgain.chartCards === 5,
    `${backAgain.canvases} canvas`,
  )
  check('往返切换无新增控制台异常', newErrors.length === 0, newErrors.slice(0, 2).join(' | '))

  /* ───────── 6. 系统设置（AI 热切换）───────── */
  console.log('\n──── 6. 系统设置 /admin/settings ────')
  await gotoReady(`${APP}/admin/settings`, '.mode-card')
  const settings = await json(`{
    path: location.pathname,
    modeCards: document.querySelectorAll('.mode-card').length,
    activeCards: document.querySelectorAll('.mode-card.active').length,
    disabledCards: document.querySelectorAll('.mode-card.disabled').length,
    modeLabels: [...document.querySelectorAll('.mc-label')].map(e => e.textContent.trim()),
    currentMode: document.querySelector('.status-bar .el-tag')?.textContent?.trim() ?? '',
    vendorTags: [...document.querySelectorAll('.status-bar .el-tag')].map(e => e.textContent.trim()),
    hasNoticeForm: !!document.querySelector('.panel .el-form'),
    hasRunInfo: document.querySelectorAll('.rows .row').length
  }`)
  check('设置页渲染', settings.path === '/admin/settings', `path=${settings.path}`)
  check('四态模式卡片', settings.modeCards === 4, settings.modeLabels.join(' / '))
  check('当前模式高亮唯一', settings.activeCards === 1, `高亮 ${settings.activeCards} 张`)
  check('厂商就绪状态可见', settings.vendorTags.length >= 3, settings.vendorTags.join(' | '))
  check('公告发布表单', settings.hasNoticeForm)
  check('运行信息区', settings.hasRunInfo >= 4, `${settings.hasRunInfo} 行`)
  console.log(`   可用性灰显的卡片数 = ${settings.disabledCards}（未配 Key 的厂商）`)

  /* ── 热切换：MOCK → 校验 → AUTO → 校验 ── */
  console.log('   · AI 模型热切换')
  const switchMock = await evaluate(`
    (async () => {
      const cards = [...document.querySelectorAll('.mode-card')];
      const mock = cards.find(c => c.textContent.includes('固定 Mock'));
      if (!mock) return 'no-card';
      mock.querySelector('.mc-btn').click();
      await new Promise(r => setTimeout(r, 2000));
      return document.querySelector('.status-bar .el-tag')?.textContent?.trim() ?? '';
    })()
  `)
  check('切到 MOCK 生效（无需重启）', switchMock === 'MOCK', `当前模式=${switchMock}`)

  /* 后端侧复核 */
  const modeFromApi = await evaluate(`
    (async () => {
      const t = localStorage.getItem('accessToken');
      const r = await fetch('/api/v1/admin/ai/provider', { headers: { Authorization: 'Bearer ' + t } });
      const j = await r.json();
      return (j.data ?? j).mode;
    })()
  `)
  check('后端模式与前端一致', modeFromApi === 'MOCK', `API mode=${modeFromApi}`)

  const switchAuto = await evaluate(`
    (async () => {
      const cards = [...document.querySelectorAll('.mode-card')];
      const auto = cards.find(c => c.textContent.includes('自动'));
      auto.querySelector('.mc-btn').click();
      await new Promise(r => setTimeout(r, 2000));
      return document.querySelector('.status-bar .el-tag')?.textContent?.trim() ?? '';
    })()
  `)
  check('切回 AUTO 生效', switchAuto === 'AUTO', `当前模式=${switchAuto}`)

  /* ── 公告发布 ── */
  const pub = await evaluate(`
    (async () => {
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
      const inputs = [...document.querySelectorAll('.panel input')];
      const titleInput = inputs.find(i => i.placeholder && i.placeholder.includes('公告标题'));
      if (!titleInput) return JSON.stringify({ err: 'no-title-input' });
      setter.call(titleInput, '【联调】平台维护公告');
      titleInput.dispatchEvent(new Event('input', { bubbles: true }));
      const ta = document.querySelector('.panel textarea');
      const taSetter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value').set;
      taSetter.call(ta, '本公告由管理端 E2E 联调脚本发布，用于验证公告发布链路。');
      ta.dispatchEvent(new Event('input', { bubbles: true }));
      await new Promise(r => setTimeout(r, 300));
      const btn = [...document.querySelectorAll('.panel .el-button')].find(b => b.textContent.includes('发布公告'));
      btn.click();
      await new Promise(r => setTimeout(r, 1600));
      const msgs = [...document.querySelectorAll('.el-message')].map(e => e.textContent.trim());
      return JSON.stringify({ msgs, titleCleared: titleInput.value === '' });
    })()
  `)
  const pubRes = JSON.parse(pub)
  check(
    '公告发布成功',
    pubRes.msgs?.some((m) => m.includes('公告已发布')),
    (pubRes.msgs ?? []).join(' | ') || pubRes.err,
  )

  /* 门户侧核对公告出现 */
  const noticeOnPortal = await evaluate(`
    (async () => {
      const r = await fetch('/api/v1/announcements?pageNum=1&pageSize=5');
      const j = await r.json();
      const list = j.data?.list ?? [];
      return JSON.stringify({ total: j.data?.total, first: list[0]?.title ?? '' });
    })()
  `)
  const np = JSON.parse(noticeOnPortal)
  check('公告公开接口可见', np.total >= 1, `共 ${np.total} 条，最新="${np.first}"`)

  /* ───────── 2. 企业审核 ───────── */
  console.log('\n──── 2. 企业审核 /admin/companies ────')
  await gotoReady(`${APP}/admin/companies`, '.filters')
  const ca = await json(`{
    path: location.pathname,
    tabs: [...document.querySelectorAll('.filters .el-radio-button')].map(e => e.textContent.replace(/\\s+/g,' ').trim()),
    rows: document.querySelectorAll('.el-table__body tbody tr.el-table__row').length,
    emptyText: document.querySelector('.el-empty__description')?.textContent?.trim() ?? '',
    hasThumb: document.querySelectorAll('.thumb, .thumb-fallback').length,
    pendingActions: document.querySelectorAll('.table .el-button').length
  }`)
  check('企业审核渲染', ca.path === '/admin/companies', `path=${ca.path}`)
  check('状态 Tab（全部/待审核/已通过/已驳回）', ca.tabs.length === 4, ca.tabs.join(' | '))
  check(
    '列表或空态正常',
    ca.rows >= 1 || ca.emptyText.length > 0,
    ca.rows >= 1 ? `${ca.rows} 行` : `空态：${ca.emptyText}`,
  )

  /* 切到"已通过"应能看到企业（种子里 company1/company2 均 APPROVED） */
  const approvedTab = await evaluate(`
    (async () => {
      const tabs = [...document.querySelectorAll('.filters .el-radio-button')];
      const t = tabs.find(e => e.textContent.includes('已通过'));
      t.querySelector('input').click();
      await new Promise(r => setTimeout(r, 1500));
      return JSON.stringify({
        rows: document.querySelectorAll('.el-table__body tbody tr.el-table__row').length,
        actionBtns: document.querySelectorAll('.table .el-button').length,
      });
    })()
  `)
  const at = JSON.parse(approvedTab)
  check('已通过企业可见', at.rows >= 1, `${at.rows} 行`)
  check(
    '🎤 非待审状态不显示通过/驳回按钮（状态门控）',
    at.actionBtns <= at.rows, // 每行只应剩「详情」一个按钮
    `按钮 ${at.actionBtns} 个 / ${at.rows} 行`,
  )

  /* 后端兜底：对非 PENDING 企业审核应被拒 */
  const dupAudit = await evaluate(`
    (async () => {
      const t = localStorage.getItem('accessToken');
      const r = await fetch('/api/v1/admin/companies/1/audit', {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t },
        body: JSON.stringify({ approved: true })
      });
      const j = await r.json();
      return JSON.stringify({ status: r.status, code: j.code, message: j.message });
    })()
  `)
  const da = JSON.parse(dupAudit)
  check('非待审企业重复审核被拒（后端守卫）', da.status !== 200, `HTTP ${da.status} code=${da.code} ${da.message}`)

  /* ───────── 3. 职位审核 ───────── */
  console.log('\n──── 3. 职位审核 /admin/jobs ────')
  await gotoReady(`${APP}/admin/jobs`, '.filters')
  const ja = await json(`{
    path: location.pathname,
    tabs: [...document.querySelectorAll('.filters .el-radio-button')].map(e => e.textContent.replace(/\\s+/g,' ').trim()),
    rows: document.querySelectorAll('.el-table__body tbody tr.el-table__row').length,
    statusTags: document.querySelectorAll('.status-cell .status-tag').length
  }`)
  check('职位审核渲染', ja.path === '/admin/jobs', `path=${ja.path}`)
  check('状态 Tab 4 个', ja.tabs.length === 4, ja.tabs.join(' | '))
  check(
    '职位列表或空态正常',
    ja.rows >= 1 || ja.statusTags === 0,
    `${ja.rows} 行 / ${ja.statusTags} 个状态标签`,
  )

  /* 预览弹窗（切到已通过，种子里必然有已审核职位） */
  const previewJob = await evaluate(`
    (async () => {
      const tabs = [...document.querySelectorAll('.filters .el-radio-button')];
      tabs.find(e => e.textContent.includes('已通过')).querySelector('input').click();
      await new Promise(r => setTimeout(r, 1500));
      const btn = [...document.querySelectorAll('.table .el-button')].find(b => b.textContent.includes('预览'));
      if (!btn) return JSON.stringify({ skipped: true });
      btn.click();
      await new Promise(r => setTimeout(r, 900));
      return JSON.stringify({
        skipped: false,
        open: !!document.querySelector('.pv-meta'),
        sections: [...document.querySelectorAll('.el-dialog h4')].map(e => e.textContent.trim()),
        hasText: (document.querySelector('.el-dialog .text')?.textContent ?? '').length > 10,
      });
    })()
  `)
  const pj = JSON.parse(previewJob)
  check(
    '职位预览弹窗（含描述与要求原文）',
    pj.skipped || (pj.open && pj.sections.length >= 2 && pj.hasText),
    pj.skipped ? '无职位（跳过）' : `段落=${pj.sections.join('/')}`,
  )
  await evaluate(`(() => { document.querySelector('.el-dialog__headerbtn')?.click(); return true })()`)

  /* ───────── 4. 用户管理（防自锁）───────── */
  console.log('\n──── 4. 用户管理 /admin/users ────')
  await gotoReady(`${APP}/admin/users`, '.table')
  const um = await json(`{
    path: location.pathname,
    rows: document.querySelectorAll('.el-table__body tbody tr.el-table__row').length,
    hasSearch: !!document.querySelector('.w180'),
    hasRoleFilter: !!document.querySelector('.w130'),
    hasAlert: !!document.querySelector('.el-alert'),
    selfTags: document.querySelectorAll('.self-tag').length,
    disabledBtns: [...document.querySelectorAll('.table .el-button')].filter(b => b.disabled).length,
    adminRows: [...document.querySelectorAll('.el-table__body tbody tr')].filter(tr => tr.textContent.includes('管理员')).length
  }`)
  check('用户管理渲染', um.path === '/admin/users', `${um.rows} 行`)
  check('搜索 + 角色筛选', um.hasSearch && um.hasRoleFilter)
  check('防自锁说明横幅', um.hasAlert)
  check('当前登录账号被标记', um.selfTags >= 1, `${um.selfTags} 处`)
  check(
    '🎤 管理员行按钮禁用（防自锁）',
    um.disabledBtns >= 1,
    `禁用 ${um.disabledBtns} 个 / 管理员行 ${um.adminRows} 行`,
  )

  /* 后端兜底：封禁自己应被拒（400） */
  const selfBan = await evaluate(`
    (async () => {
      const t = localStorage.getItem('accessToken');
      const me = JSON.parse(localStorage.getItem('user') || '{}');
      const r = await fetch('/api/v1/admin/users/' + me.id + '/status', {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t },
        body: JSON.stringify({ status: 0 })
      });
      const j = await r.json();
      return JSON.stringify({ status: r.status, code: j.code, message: j.message, myId: me.id });
    })()
  `)
  const sban = JSON.parse(selfBan)
  check(
    '🎤 封禁自己被后端拒绝（防自锁兜底）',
    sban.status !== 200,
    `HTTP ${sban.status} code=${sban.code} ${sban.message}`,
  )

  /* 后端兜底：封禁其他管理员也应被拒（403） */
  const banAdmin = await evaluate(`
    (async () => {
      const t = localStorage.getItem('accessToken');
      const r = await fetch('/api/v1/admin/users?pageNum=1&pageSize=100&roleKey=ADMIN', {
        headers: { Authorization: 'Bearer ' + t }
      });
      const j = await r.json();
      const admin = (j.data?.list ?? [])[0];
      if (!admin) return JSON.stringify({ skipped: true });
      const r2 = await fetch('/api/v1/admin/users/' + admin.id + '/status', {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t },
        body: JSON.stringify({ status: 0 })
      });
      const j2 = await r2.json();
      return JSON.stringify({ skipped: false, status: r2.status, code: j2.code, message: j2.message, username: admin.username });
    })()
  `)
  const ba = JSON.parse(banAdmin)
  check(
    '🎤 封禁管理员账号被拒（403 兜底）',
    ba.skipped || ba.status !== 200,
    ba.skipped ? '（未查到管理员）' : `目标=${ba.username} HTTP ${ba.status} ${ba.message}`,
  )

  /* ───────── 控制台异常 ───────── */
  console.log('\n──── 控制台异常 ────')
  const real = consoleErrors.filter(
    (e) => !/Failed to load resource|401|403|429|Network|net::|ResizeObserver/i.test(e),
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
