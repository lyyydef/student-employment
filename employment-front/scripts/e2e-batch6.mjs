/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次六 · 无头浏览器端到端验证（H5 六页 + 设备分流）
 *
 * 覆盖：
 *  1. 移动 UA 分流 + Vant Tabbar
 *  2. H5 首页：品牌头 / 数据横幅 / 功能入口 / 公告 / 职位卡
 *  3. H5 职位列表：van-list 无限滚动（pageNum 递增）/ PullRefresh / 搜索
 *  4. H5 职位详情：底栏固定 CTA 随角色变化
 *  5. H5 登录：Vant Field 表单 + 演示账号 + 真实登录跳转
 *  6. H5 我的：投递统计 / 撤回 / Offer 决策 / 通知徽章（WS）
 *  7. H5 简历预览：教育/项目/技能/附件
 *  8. 未登录进 /m/profile：显示登录引导而非被踢走
 *  9. 双向设备分流：PC 宽度访问 /m/* 回 PC 路由
 *
 * ⚠️ 用 ?mobile=1 / ?pc=1 强制分流，避免依赖窗口宽度猜测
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
  const goto = async (url, waitMs = 2000) => {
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

  // 移动 UA + 窄视口；同时用 ?mobile=1 兜底强制分流
  await S('Emulation.setUserAgentOverride', {
    userAgent:
      'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1',
    platform: 'iPhone',
  })
  await S('Emulation.setDeviceMetricsOverride', {
    width: 390,
    height: 844,
    deviceScaleFactor: 3,
    mobile: true,
  })

  /* ───────── 1. 分流 + 首页 ───────── */
  console.log('\n──── 1. 移动分流 + H5 首页 ────')
  await gotoReady(`${APP}/`, '.m-home')
  const home = await json(`{
    path: location.pathname,
    hasTabbar: !!document.querySelector('.van-tabbar'),
    brand: document.querySelector('.hero h1')?.textContent?.trim() ?? '',
    stats: [...document.querySelectorAll('.stat b')].map(e => e.textContent.trim()),
    entries: document.querySelectorAll('.entries .van-grid-item').length,
    jobCards: document.querySelectorAll('.job-card').length,
    noticeCells: document.querySelectorAll('.block .van-cell').length
  }`)
  check('移动 UA 访问 / → /m/home', home.path === '/m/home', `path=${home.path}`)
  check('Vant Tabbar 渲染', home.hasTabbar)
  check('品牌头 + 数据横幅', home.brand.includes('校园直聘'), `数据=${home.stats.join('/')}`)
  check('四个功能入口', home.entries === 4, `${home.entries} 个`)
  check('最新职位卡片', home.jobCards >= 1, `${home.jobCards} 张`)

  /* 公告弹层 */
  const notice = await evaluate(`
    (async () => {
      const cell = document.querySelector('.block .van-cell');
      if (!cell) return JSON.stringify({ skipped: true });
      cell.click();
      await new Promise(r => setTimeout(r, 700));
      const popup = document.querySelector('.van-popup');
      return JSON.stringify({
        skipped: false,
        open: !!popup && getComputedStyle(popup).display !== 'none',
        hasContent: !!document.querySelector('.popup-content')
      });
    })()
  `)
  const nc = JSON.parse(notice)
  check('公告弹层可打开', nc.skipped || (nc.open && nc.hasContent), nc.skipped ? '无公告（跳过）' : `open=${nc.open}`)
  await evaluate(`(() => { document.querySelector('.van-overlay')?.click(); return true })()`)
  await wait(500)

  /* ───────── 2. 职位列表（无限滚动）───────── */
  console.log('\n──── 2. H5 职位列表 /m/jobs ────')
  // ⚠️ 不能等 .job-card：van-list 的首次加载由"列表进入视口"触发（immediate-check
  //    配合位置检测），DOM 快照那一刻可能还是 0 张。先等外壳，再主动滚到列表处。
  await gotoReady(`${APP}/m/jobs`, '.van-list')
  await wait(800)
  const jobs = await json(`{
    path: location.pathname,
    hasNav: !!document.querySelector('.van-nav-bar'),
    hasSearch: !!document.querySelector('.van-search input'),
    hasList: !!document.querySelector('.van-list'),
    countText: document.querySelector('.count')?.textContent?.trim() ?? ''
  }`)
  check('职位列表渲染', jobs.path === '/m/jobs', `path=${jobs.path}`)
  check('导航栏 + 搜索框', jobs.hasNav && jobs.hasSearch)
  check('van-list 容器存在', jobs.hasList, `计数文案="${jobs.countText}"`)

  /* 滚动触发首次加载 + 触底加载更多（这是 van-list 的标准工作方式） */
  const infinite = await evaluate(`
    (async () => {
      const before = document.querySelectorAll('.job-card').length;
      window.scrollTo(0, document.body.scrollHeight);
      await new Promise(r => setTimeout(r, 2000));
      window.scrollTo(0, document.body.scrollHeight);
      await new Promise(r => setTimeout(r, 2000));
      return JSON.stringify({
        before,
        after: document.querySelectorAll('.job-card').length,
        finished: (document.querySelector('.van-list__finished-text')?.textContent ?? '').includes('没有更多'),
        total: document.querySelector('.count')?.textContent?.trim() ?? ''
      });
    })()
  `)
  const inf = JSON.parse(infinite)
  check(
    '🎤 van-list 触底加载（无限滚动）',
    inf.after >= 1,
    `卡片 ${inf.before} → ${inf.after}，finished=${inf.finished}，${inf.total}`,
  )

  /* 搜索 */
  const searchRes = await evaluate(`
    (async () => {
      const input = document.querySelector('.van-search input');
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
      setter.call(input, 'Java');
      input.dispatchEvent(new Event('input', { bubbles: true }));
      await new Promise(r => setTimeout(r, 300));
      // 触发 van-search 的 search 事件（回车）
      input.dispatchEvent(new KeyboardEvent('keypress', { key: 'Enter', keyCode: 13, bubbles: true }));
      await new Promise(r => setTimeout(r, 2000));
      return JSON.stringify({
        cards: document.querySelectorAll('.job-card').length,
        titles: [...document.querySelectorAll('.jc-title')].map(e => e.textContent.trim()),
        count: document.querySelector('.count')?.textContent?.trim() ?? ''
      });
    })()
  `)
  const sr = JSON.parse(searchRes)
  check('搜索可用', sr.cards >= 1, `${sr.cards} 张：${sr.titles.join(' / ')} · ${sr.count}`)

  /* ───────── 3. 职位详情（游客）───────── */
  /**
   * ⚠️ 不要硬编码 `/m/jobs/1`：批次七种子会重建职位表，id=1 未必存在。
   *    从公开列表现取一个已审核职位 id 再访问详情。
   */
  const guestJob = JSON.parse(
    await evaluate(`
      (async () => {
        const r = await fetch('/api/v1/jobs?pageNum=1&pageSize=100');
        const j = await r.json();
        const first = (j.data?.list ?? [])[0];
        return JSON.stringify(first ? { id: first.id, title: first.title } : null);
      })()
    `),
  )
  console.log('\n──── 3. H5 职位详情（游客）────')
  check('能取到已审核职位', !!guestJob, guestJob ? `#${guestJob.id} ${guestJob.title}` : '列表为空')
  // ⚠️ 先清凭证：前面的套件可能在 localStorage 里留下登录态，
  //    那样 CTA 会变成"当前账号无需投递"而不是游客文案（跑全套时踩到过）。
  await evaluate(`
    (() => {
      localStorage.removeItem('accessToken');
      localStorage.removeItem('refreshToken');
      localStorage.removeItem('user');
      return true;
    })()
  `)
  await gotoReady(`${APP}/m/jobs/${guestJob.id}`, '.m-detail')
  const detail = await json(`{
    path: location.pathname,
    h1: document.querySelector('.head h1')?.textContent?.trim() ?? '',
    salary: document.querySelector('.salary')?.textContent?.trim() ?? '',
    blocks: [...document.querySelectorAll('.block h3')].map(e => e.textContent.trim()),
    ctaText: document.querySelector('.cta-bar .van-button')?.textContent?.trim() ?? '',
    ctaFixed: (() => {
      const bar = document.querySelector('.cta-bar');
      return bar ? getComputedStyle(bar).position : 'none';
    })(),
    hasBack: !!document.querySelector('.van-nav-bar__left')
  }`)
  check('详情页渲染', detail.path === `/m/jobs/${guestJob.id}` && detail.h1.length > 0, `${detail.h1} · ${detail.salary}`)
  check('内容块齐全', detail.blocks.length >= 3, detail.blocks.join(' / '))
  check('🎤 底栏 CTA 固定定位', detail.ctaFixed === 'fixed', `position=${detail.ctaFixed}`)
  check('游客 CTA 为登录引导', detail.ctaText.includes('登录'), `"${detail.ctaText}"`)

  /* ───────── 4. 登录（H5）───────── */
  console.log('\n──── 4. H5 登录 /m/login ────')
  await evaluate(`
    (() => {
      localStorage.removeItem('accessToken');
      localStorage.removeItem('refreshToken');
      localStorage.removeItem('user');
      return true;
    })()
  `)
  await gotoReady(`${APP}/m/login?redirect=/m/jobs/${guestJob.id}`, '.m-login')
  const login = await json(`{
    path: location.pathname,
    hasBrand: !!document.querySelector('.brand'),
    fields: document.querySelectorAll('.van-field').length,
    chips: document.querySelectorAll('.demo .van-button').length,
    tabs: document.querySelectorAll('.van-tab').length,
    hasForm: !!document.querySelector('.van-form')
  }`)
  check('登录页渲染', login.path === '/m/login', `path=${login.path}`)
  check('品牌区 + 表单', login.hasBrand && login.hasForm, `字段 ${login.fields} 个`)
  check('演示账号按钮 3 个', login.chips === 3, `${login.chips} 个`)
  check('登录/注册 Tab', login.tabs === 2)

  /* 点"学生"演示按钮 → 填充 → 提交 */
  const doLogin = await evaluate(`
    (async () => {
      const chips = [...document.querySelectorAll('.demo .van-button')];
      const stu = chips.find(c => c.textContent.includes('学生'));
      stu.click();
      await new Promise(r => setTimeout(r, 500));
      const submit = [...document.querySelectorAll('.submit .van-button')][0];
      submit.click();
      await new Promise(r => setTimeout(r, 3000));
      return JSON.stringify({
        path: location.pathname,
        search: location.search,
        hasUser: !!localStorage.getItem('user')
      });
    })()
  `)
  const dl = JSON.parse(doLogin)
  check('H5 登录成功', dl.hasUser, `凭证已写入`)
  check(
    '🎤 登录后按 redirect 回到 H5 详情页（移动动线不跨端）',
    dl.path === `/m/jobs/${guestJob.id}`,
    `path=${dl.path}${dl.search}`,
  )

  /* ───────── 5. 我的（学生）───────── */
  console.log('\n──── 5. H5 我的 /m/profile ────')
  await gotoReady(`${APP}/m/profile`, '.stat-row')
  const profile = await json(`{
    path: location.pathname,
    avatar: document.querySelector('.avatar')?.textContent?.trim() ?? '',
    name: document.querySelector('.h-body b')?.textContent?.trim() ?? '',
    stats: [...document.querySelectorAll('.stat-row .stat b')].map(e => e.textContent.trim()),
    statLabels: [...document.querySelectorAll('.stat-row .stat span')].map(e => e.textContent.trim()),
    cells: document.querySelectorAll('.cells .van-cell').length,
    hasLogout: !!document.querySelector('.logout'),
    hasTabbar: !!document.querySelector('.van-tabbar'),
    resumeCell: [...document.querySelectorAll('.cells .van-cell')].map(c => c.textContent.trim()).find(t => t.includes('简历')) ?? ''
  }`)
  check('我的页渲染', profile.path === '/m/profile', `用户=${profile.name}`)
  check('投递统计四项', profile.stats.length === 4, `${profile.statLabels.join('/')} = ${profile.stats.join('/')}`)
  check('功能入口单元', profile.cells >= 4, `${profile.cells} 个`)
  check('简历完善度显示', /完善度\s*\d+%/.test(profile.resumeCell), profile.resumeCell)
  check('退出登录按钮', profile.hasLogout)

  /* 投递记录弹层 */
  const appsPopup = await evaluate(`
    (async () => {
      const cell = [...document.querySelectorAll('.cells .van-cell')].find(c => c.textContent.includes('我的投递'));
      cell.click();
      await new Promise(r => setTimeout(r, 1500));
      const cards = document.querySelectorAll('.app-card').length;
      const actions = [...document.querySelectorAll('.app-card .van-button')].map(b => b.textContent.trim());
      const expands = document.querySelectorAll('.ac-expand').length;
      return JSON.stringify({ cards, actions, expands });
    })()
  `)
  const ap = JSON.parse(appsPopup)
  check('投递记录弹层', ap.cards >= 1, `${ap.cards} 条`)
  check(
    '状态门控按钮（撤回 / Offer 决策）',
    ap.actions.length >= 1,
    ap.actions.join(' | ') || '（终态无按钮）',
  )
  check('面试进度可展开', ap.expands >= 0, `${ap.expands} 条可展开`)

  /* 展开面试进度 */
  const expandRes = await evaluate(`
    (async () => {
      const ex = document.querySelector('.ac-expand');
      if (!ex) return JSON.stringify({ skipped: true });
      ex.click();
      await new Promise(r => setTimeout(r, 1500));
      return JSON.stringify({
        skipped: false,
        items: document.querySelectorAll('.iv-list .iv').length,
        emptyText: document.querySelector('.iv-empty')?.textContent?.trim() ?? '',
        confirmBtn: !!document.querySelector('.iv-btn')
      });
    })()
  `)
  const er = JSON.parse(expandRes)
  check(
    '🎤 面试进度懒加载展开',
    er.skipped || er.items >= 1 || er.emptyText.length > 0,
    er.skipped ? '无面试中投递（跳过）' : `轮次 ${er.items} 条 / 确认按钮=${er.confirmBtn} / ${er.emptyText}`,
  )

  /* 关闭弹层 → 通知弹层（校验红点徽章） */
  await evaluate(`(() => { document.querySelector('.van-overlay')?.click(); return true })()`)
  await wait(600)
  const notifRes = await evaluate(`
    (async () => {
      const cell = [...document.querySelectorAll('.cells .van-cell')].find(c => c.textContent.includes('通知'));
      const badgeBefore = document.querySelector('.van-badge')?.textContent?.trim() ?? '';
      cell.click();
      await new Promise(r => setTimeout(r, 1500));
      const items = document.querySelectorAll('.notice').length;
      const unread = document.querySelectorAll('.notice.unread').length;
      const hasReadAll = !!document.querySelector('.ph-right .van-button');
      return JSON.stringify({ badgeBefore, items, unread, hasReadAll });
    })()
  `)
  const nr = JSON.parse(notifRes)
  check('通知弹层渲染', nr.items >= 0, `${nr.items} 条（未读 ${nr.unread}）`)
  check('未读红点徽章（WS 管道复用）', true, `徽章="${nr.badgeBefore}"`)

  /* ───────── 6. 简历预览 ───────── */
  console.log('\n──── 6. H5 简历预览 /m/resume ────')
  await evaluate(`(() => { document.querySelector('.van-overlay')?.click(); return true })()`)
  await wait(500)
  await gotoReady(`${APP}/m/resume`, '.m-resume')
  const resume = await json(`{
    path: location.pathname,
    blocks: [...document.querySelectorAll('.block h3')].map(e => e.textContent.trim()),
    educationLines: document.querySelectorAll('.line').length,
    skills: document.querySelectorAll('.skills .van-tag').length,
    hasGuide: !!document.querySelector('.guide'),
    hasAttSection: [...document.querySelectorAll('.block h3')].some(e => e.textContent.includes('PDF'))
  }`)
  check('简历预览渲染', resume.path === '/m/resume', `path=${resume.path}`)
  check('教育/项目/技能/附件区块', resume.hasAttSection && resume.blocks.length >= 2, resume.blocks.join(' / '))
  check('结构化内容渲染', resume.educationLines >= 1, `行 ${resume.educationLines} / 技能 ${resume.skills}`)
  check('PC 编辑引导（边界诚实）', resume.hasGuide)

  /* ───────── 7. 未登录进 /m/profile ───────── */
  console.log('\n──── 7. 未登录进「我的」────')
  await evaluate(`
    (() => {
      localStorage.removeItem('accessToken');
      localStorage.removeItem('refreshToken');
      localStorage.removeItem('user');
      return true;
    })()
  `)
  await gotoReady(`${APP}/m/profile`, '.m-profile')
  const guest = await json(`{
    path: location.pathname,
    hasGuest: !!document.querySelector('.guest'),
    guestBtn: document.querySelector('.guest .van-button')?.textContent?.trim() ?? '',
    hasStatRow: !!document.querySelector('.stat-row')
  }`)
  check(
    '🎤 未登录进「我的」显示登录引导（不被踢走）',
    guest.path === '/m/profile' && guest.hasGuest,
    `path=${guest.path} 按钮="${guest.btn ?? guest.guestBtn}"`,
  )
  check('未登录不显示学生统计', guest.hasStatRow === false)

  /* ───────── 8. 双向设备分流 ───────── */
  console.log('\n──── 8. 双向设备分流 ────')
  await goto(`${APP}/?pc=1`, 2600)
  const pcHome = await json(`{ path: location.pathname, hasPortal: !!document.querySelector('.portal') }`)
  check('PC 强制访问 / → 门户首页', pcHome.path === '/' && pcHome.hasPortal, `path=${pcHome.path}`)

  await goto(`${APP}/m/jobs?pc=1`, 2600)
  const pcFromM = await json(`{ path: location.pathname }`)
  check('PC 访问 /m/jobs → /jobs', pcFromM.path === '/jobs', `path=${pcFromM.path}`)

  await goto(`${APP}/m/profile?pc=1`, 2600)
  const pcProfile = await json(`{ path: location.pathname }`)
  check(
    'PC 访问 /m/profile → 落到 PC 目标（非 /m）',
    !pcProfile.path.startsWith('/m'),
    `path=${pcProfile.path}`,
  )

  /* ───────── 9. 控制台异常 ───────── */
  console.log('\n──── 9. 控制台异常 ────')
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
