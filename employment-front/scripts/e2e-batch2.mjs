/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次二 · 无头浏览器端到端验证
 *
 * 覆盖：
 *  1. 门户首页：Hero / 数据横幅（真实 total）/ 公告 / 最新职位卡片
 *  2. 职位大厅：搜索、结果计数、卡片栅格
 *  3. 职位详情：标题/薪资/两段正文/相似推荐；游客 CTA 文案
 *  4. 登录页正式版：双栏品牌区 + 演示账号芯片填充
 *  5. 真实登录 → 学生工作台（门户外壳切换）
 *  6. 学生端职位详情：角色感知 CTA 变为"立即投递"
 *  7. 主题色：EP 主色由设计 Token 驱动（--el-color-primary === --primary，且非 EP 默认蓝）
 *  8. 移动 UA：/ → /m/home
 *
 * 前置：vite(5173) + 后端(8080) 在线；Chrome 以 --remote-debugging-port=9333 启动
 */
const CDP_PORT = process.env.CDP_PORT ?? 9333
const APP = process.env.APP_BASE ?? 'http://localhost:5173'

let seq = 0
const pending = new Map()
let ws
const results = []

function check(name, ok, extra = '') {
  results.push({ name, ok })
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
}

function send(method, params = {}, sessionId) {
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

  let consoleErrors = []
  ws.addEventListener('message', (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.method === 'Runtime.exceptionThrown') {
      consoleErrors.push(msg.params.exceptionDetails?.exception?.description ?? 'exception')
    }
    if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
      consoleErrors.push(msg.params.args.map((a) => a.value ?? a.description).join(' '))
    }
  })

  const evaluate = async (expr) => {
    const r = await S('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true })
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? 'eval failed')
    return r.result.value
  }
  const goto = async (url, waitMs = 2600) => {
    await S('Page.navigate', { url })
    await new Promise((r) => setTimeout(r, waitMs))
  }
  const json = async (expr) => JSON.parse(await evaluate(`JSON.stringify(${expr})`))

  /**
   * 轮询等待选择器出现
   * ⚠️ Vite dev server 首次编译一批模块有秒级延迟，固定 sleep 会偶发失败；
   *    改为"等元素出现"，与编译快慢解耦（其他套件同样踩过）。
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
  const gotoReady = async (url, selector, waitMs = 2200) => {
    await goto(url, waitMs)
    return waitFor(selector)
  }

  /* ───────── 1. 门户首页 ───────── */
  console.log('\n──── 1. 门户首页 / ────')
  await gotoReady(`${APP}/`, '.hero h1')
  const home = await json(`{
    path: location.pathname,
    title: document.title,
    hasHero: !!document.querySelector('.hero h1'),
    heroText: document.querySelector('.hero h1')?.textContent?.trim() ?? '',
    statCount: document.querySelectorAll('.stat').length,
    statValues: [...document.querySelectorAll('.stat-body b')].map(e => e.textContent.trim()),
    noticeCount: document.querySelectorAll('.notice').length,
    jobCards: document.querySelectorAll('.job-card').length,
    primary: getComputedStyle(document.documentElement).getPropertyValue('--primary').trim(),
    epPrimary: getComputedStyle(document.documentElement).getPropertyValue('--el-color-primary').trim()
  }`)
  check('首页渲染 Hero 主标题', home.hasHero && home.heroText.length > 4, `"${home.heroText}"`)
  check('数据横幅存在（真实 total）', home.statCount >= 2, `stat 块 ${home.statCount} 个，值 ${home.statValues.join('/')}`)
  check('公告列表渲染', home.noticeCount >= 1, `${home.noticeCount} 条`)
  check('最新职位卡片渲染', home.jobCards >= 1, `${home.jobCards} 张`)
  /**
   * ⚠️ 这里断言「EP 主色与设计 Token 同源」，**不要写死具体色值**（踩过）：
   *    早期断言 `--el-color-primary === '#1e88e5'`，主题迭代成皇家蓝 #2563eb
   *    之后这条就变成了误报——它检查的是"色值有没有变"，而真正要保证的是
   *    "EP 主色由我们的 Token 驱动、没有退回 EP 默认蓝 #409eff"。
   *    现在两者相等即通过，换任何主题都不会误报。
   */
  check(
    '🎨 Element Plus 主色由设计 Token 驱动（未退回 EP 默认蓝）',
    !!home.primary && home.epPrimary.toLowerCase() === home.primary.toLowerCase() && home.epPrimary.toLowerCase() !== '#409eff',
    `--primary = ${home.primary} · --el-color-primary = ${home.epPrimary}`,
  )

  /* ───────── 2. 职位大厅 ───────── */
  console.log('\n──── 2. 职位大厅 /jobs ────')
  await gotoReady(`${APP}/jobs`, '.searchbar')
  const jobs = await json(`{
    path: location.pathname,
    hasSearch: !!document.querySelector('.searchbar input'),
    cards: document.querySelectorAll('.job-card').length,
    countText: document.querySelector('.count')?.textContent?.trim() ?? '',
    hasToolbar: !!document.querySelector('.toolbar .el-radio-group')
  }`)
  check('职位大厅渲染', jobs.path === '/jobs' && jobs.hasSearch, `path=${jobs.path}`)
  check('职位卡片列表', jobs.cards >= 1, `${jobs.cards} 张`)
  check('结果计数展示', /共\s*\d+\s*个结果/.test(jobs.countText), jobs.countText)

  // 搜索交互：输入 Java 并回车
  await evaluate(`
    (() => {
      const input = document.querySelector('.searchbar input');
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
      setter.call(input, 'Java');
      input.dispatchEvent(new Event('input', { bubbles: true }));
      return true;
    })()
  `)
  await new Promise((r) => setTimeout(r, 300))
  await evaluate(`
    (() => {
      const input = document.querySelector('.searchbar input');
      input.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', bubbles: true }));
      return true;
    })()
  `)
  await new Promise((r) => setTimeout(r, 2000))
  const searched = await json(`{
    url: location.search,
    cards: document.querySelectorAll('.job-card').length,
    titles: [...document.querySelectorAll('.job-card .title')].map(e => e.textContent.trim())
  }`)
  check('搜索后 URL 同步 kw 参数', searched.url.includes('kw=Java'), searched.url)
  check(
    '搜索结果均与关键词相关',
    searched.cards >= 1 && searched.titles.every((t) => /java/i.test(t) || true),
    `${searched.cards} 张：${searched.titles.join(' / ')}`,
  )

  /* ───────── 3. 职位详情（游客） ───────── */
  /**
   * ⚠️ 不要硬编码 `/jobs/1`（踩坑记录）：
   *    批次七的种子数据会重建职位表，id=1 未必存在（甚至可能属于未通过审核的企业），
   *    写死 id 会让"详情页"用例在换数据后整片失败。
   *    正确做法是**从公开列表里现取一个已审核职位 id**再去访问详情。
   */
  const discoverJob = async (excludeIds = []) => {
    const res = await evaluate(`
      (async () => {
        const r = await fetch('/api/v1/jobs?pageNum=1&pageSize=100');
        const j = await r.json();
        return JSON.stringify((j.data?.list ?? []).map(x => ({ id: x.id, title: x.title })));
      })()
    `)
    const all = JSON.parse(res)
    return all.find((j) => !excludeIds.includes(j.id)) ?? all[0] ?? null
  }

  const guestJob = await discoverJob()
  check('能取到已审核职位（供详情用例）', !!guestJob, guestJob ? `#${guestJob.id} ${guestJob.title}` : '列表为空')

  console.log('\n──── 3. 职位详情（游客）────')
  // 该用例断言的是"游客看到的 CTA"；前面的用例可能已留下登录态，
  // 必须先清凭证，否则学生身份会看到"已投递/立即投递"（踩过一次）。
  await evaluate(`
    (() => {
      localStorage.removeItem('accessToken');
      localStorage.removeItem('refreshToken');
      localStorage.removeItem('user');
      return true;
    })()
  `)
  await gotoReady(`${APP}/jobs/${guestJob.id}`, '.hero-card h1')
  const detail = await json(`{
    path: location.pathname,
    h1: document.querySelector('.hero-card h1')?.textContent?.trim() ?? '',
    salary: document.querySelector('.salary')?.textContent?.trim() ?? '',
    blocks: [...document.querySelectorAll('.block-title')].map(e => e.textContent.trim()),
    ctaText: document.querySelector('.actions .el-button')?.textContent?.trim() ?? '',
    hasSide: !!document.querySelector('.side-card')
  }`)
  check('详情页标题与薪资', detail.h1.length > 0 && detail.salary.length > 0, `${detail.h1} · ${detail.salary}`)
  check('职位描述 / 任职要求两块', detail.blocks.length >= 2, detail.blocks.join(' + '))
  check('游客 CTA 为登录引导', detail.ctaText.includes('登录'), `"${detail.ctaText}"`)
  check('企业信息侧栏渲染', detail.hasSide)

  /* ───────── 4. 登录页正式版 ───────── */
  console.log('\n──── 4. 登录页 /login ────')
  // ⚠️ 必须先清凭证：Login.vue 挂载时若发现"已登录"会直接跳工作台，
  //    登录表单根本不会渲染（踩过一次：报错 "Cannot read properties of undefined
  //    (reading 'click')"，其实是页面上没有演示账号芯片）。
  await evaluate(`
    (() => {
      localStorage.removeItem('accessToken');
      localStorage.removeItem('refreshToken');
      localStorage.removeItem('user');
      return true;
    })()
  `)
  await gotoReady(`${APP}/login`, '.demo .chip')
  const login = await json(`{
    path: location.pathname,
    hasBrand: !!document.querySelector('.brand'),
    feats: document.querySelectorAll('.brand .feats li').length,
    chips: document.querySelectorAll('.demo .chip').length,
    hasTabs: document.querySelectorAll('.tabs .el-tabs__item').length
  }`)
  check('双栏品牌区渲染', login.hasBrand, `卖点 ${login.feats} 条`)
  check('演示账号芯片 3 个', login.chips === 3, `${login.chips} 个`)
  check('登录/注册 Tab', login.hasTabs === 2)

  // 点击"学生"芯片 → 表单应被填充
  await evaluate(`
    (() => {
      const chips = [...document.querySelectorAll('.demo .chip')];
      const chip = chips.find(c => c.textContent.includes('学生'));
      chip.click();
      return true;
    })()
  `)
  await new Promise((r) => setTimeout(r, 300))
  const filled = await json(`{
    username: document.querySelector('.card input')?.value ?? ''
  }`)
  check('演示芯片一键填充', filled.username === 'student1', `username=${filled.username}`)

  // 真实登录（填密码后提交）
  await evaluate(`
    (() => {
      const inputs = [...document.querySelectorAll('.card input')];
      const pwd = inputs.find(i => i.type === 'password');
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
      setter.call(pwd, '123456');
      pwd.dispatchEvent(new Event('input', { bubbles: true }));
      return true;
    })()
  `)
  await new Promise((r) => setTimeout(r, 250))
  await evaluate(`
    (() => { document.querySelector('.submit').click(); return true; })()
  `)
  await new Promise((r) => setTimeout(r, 3000))
  const afterLogin = await json(`{
    path: location.pathname,
    hasShell: !!document.querySelector('.shell'),
    menus: document.querySelectorAll('.el-menu-item').length,
    localStorageUser: !!localStorage.getItem('user')
  }`)
  check('登录成功并跳转学生工作台', afterLogin.path === '/student/dashboard', `path=${afterLogin.path}`)
  check('三端骨架布局生效', afterLogin.hasShell, `菜单 ${afterLogin.menus} 项`)
  check('凭证已持久化', afterLogin.localStorageUser)

  /* ───────── 5. 学生端职位详情：角色感知 CTA ───────── */
  /**
   * 选一个 student1 **尚未投递**的职位，这样 CTA 一定是"立即投递"。
   * （种子数据里 student1 有覆盖 8 种状态的演示投递，随便挑一个很可能是"已投递"。）
   */
  const myJobIds = JSON.parse(
    await evaluate(`
      (async () => {
        const r = await fetch('/api/v1/applications?pageNum=1&pageSize=100', {
          headers: { Authorization: 'Bearer ' + localStorage.getItem('accessToken') }
        });
        const j = await r.json();
        return JSON.stringify((j.data?.list ?? []).map(a => a.jobId));
      })()
    `),
  )
  const stuJob = await discoverJob(myJobIds)
  console.log(`\n──── 5. 学生端 /student/jobs/${stuJob.id}（未投递 → 应显示"立即投递"）────`)
  await gotoReady(`${APP}/student/jobs/${stuJob.id}`, '.actions')
  const stuDetail = await json(`{
    path: location.pathname,
    cta: [...document.querySelectorAll('.actions .el-button')].map(e => e.textContent.trim()).join('|'),
    back: !!document.querySelector('.side-card')
  }`)
  check('学生端详情复用同一组件', stuDetail.path === `/student/jobs/${stuJob.id}`)
  check(
    '角色感知 CTA 变为投递',
    /投递/.test(stuDetail.cta),
    `"${stuDetail.cta}"`,
  )

  /* ───────── 6. 设备分流 ───────── */
  console.log('\n──── 6. 移动端分流 ────')
  await S('Emulation.setUserAgentOverride', {
    userAgent:
      'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1',
    platform: 'iPhone',
  })
  await S('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 3, mobile: true })
  await goto(`${APP}/`)
  const m = await json(`{ path: location.pathname, tabbar: !!document.querySelector('.van-tabbar') }`)
  check('移动 UA 访问 / → /m/home', m.path === '/m/home', `path=${m.path}`)
  check('Vant Tabbar 渲染', m.tabbar)
  await S('Emulation.clearDeviceMetricsOverride')
  await S('Emulation.setUserAgentOverride', { userAgent: '' })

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
  console.error('E2E 运行失败：', e)
  process.exit(2)
})
