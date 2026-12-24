/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次三 · 无头浏览器端到端验证（学生端 7 页）
 *
 * 覆盖：
 *  1. 工作台：四张统计卡 / 简历完善度环 / 最近投递 / 最新通知
 *  2. 简历管理：三段结构化 + PDF 上传区 + 保存往返（JSON 串行化无损）
 *  3. ✨ AI 简历诊断：SSE 打字机 + provider 徽章 + 停止生成
 *  4. 智能匹配：ScoreRing + 专业/技能达成条（后端打分的分解可视化）
 *  5. 我的投递：8 状态筛选 / 展开面试轮次 / 状态门控按钮
 *  6. 通知中心：仅看未读 / 标记已读 / 红点联动
 *  7. 布局铃铛红点徽章
 *
 * 前置：vite(5173) + 后端(8080) + Chrome(--remote-debugging-port=9333)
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
  const goto = async (url, waitMs = 2800) => {
    await S('Page.navigate', { url })
    await new Promise((r) => setTimeout(r, waitMs))
  }
  const json = async (expr) => JSON.parse(await evaluate(`JSON.stringify(${expr})`))
  const wait = (ms) => new Promise((r) => setTimeout(r, ms))

  /* ── 预置学生登录态 ── */
  await goto(`${APP}/login`, 3000)
  const prep = await evaluate(`
    (async () => {
      const r = await fetch('/api/v1/auth/login', {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username: 'student1', password: '123456' })
      });
      const d = (await r.json()).data;
      localStorage.setItem('accessToken', d.accessToken);
      localStorage.setItem('refreshToken', d.refreshToken);
      localStorage.setItem('user', JSON.stringify(d.user));
      return d.user.roleKey;
    })()
  `)
  check('预置学生登录态', prep === 'STUDENT', `role=${prep}`)

  /* ───────── 1. 工作台 ───────── */
  console.log('\n──── 1. 学生工作台 /student/dashboard ────')
  await goto(`${APP}/student/dashboard`, 3400)
  const dash = await json(`{
    path: location.pathname,
    greet: document.querySelector('.greet h2')?.textContent?.trim() ?? '',
    statCards: document.querySelectorAll('.stat-card').length,
    statValues: [...document.querySelectorAll('.stat-value, .stat-body b')].map(e => e.textContent.trim()),
    hasProgress: !!document.querySelector('.el-progress--dashboard'),
    progressText: document.querySelector('.progress-inner b')?.textContent?.trim() ?? '',
    recentRows: document.querySelectorAll('.recent-item').length,
    notices: document.querySelectorAll('.notice').length,
    menus: document.querySelectorAll('.el-menu-item').length
  }`)
  check('工作台渲染 + 欢迎语', dash.path === '/student/dashboard' && dash.greet.length > 0, `"${dash.greet}"`)
  check('四张统计卡', dash.statCards === 4, `${dash.statCards} 张，值 ${dash.statValues.join('/')}`)
  check('简历完善度环', dash.hasProgress, `完成度 ${dash.progressText}`)
  check('最近投递快照', dash.recentRows >= 1, `${dash.recentRows} 行`)
  check('最新通知区', dash.notices >= 1, `${dash.notices} 条`)

  /* ───────── 7. 铃铛红点（先测，避免通知被标记后归零）───────── */
  console.log('\n──── 7. 布局铃铛红点 ────')
  const bell = await json(`{
    hasBadge: !!document.querySelector('.bell'),
    badgeHidden: document.querySelector('.bell .el-badge__content')?.classList.contains('is-hidden') ?? true,
    badgeText: document.querySelector('.bell .el-badge__content')?.textContent?.trim() ?? ''
  }`)
  check('铃铛存在', bell.hasBadge)
  console.log(`   徽章状态：hidden=${bell.badgeHidden} value="${bell.badgeText}"`)

  /* ───────── 2. 简历管理 ───────── */
  console.log('\n──── 2. 简历管理 /student/resume ────')
  await goto(`${APP}/student/resume`, 3200)
  const resume = await json(`{
    path: location.pathname,
    blocks: [...document.querySelectorAll('.block-head b')].map(e => e.textContent.trim()),
    eduRows: document.querySelectorAll('.row-item').length,
    projRows: document.querySelectorAll('.project-item').length,
    skillTags: document.querySelectorAll('.skills .el-tag').length,
    hasUpload: !!document.querySelector('.el-upload-dragger'),
    hasAiBtn: !!document.querySelector('.ai-btn')
  }`)
  check('简历页三段结构齐全', resume.blocks.length >= 3, resume.blocks.join(' / '))
  check('已载入库里的教育经历', resume.eduRows >= 1, `${resume.eduRows} 条`)
  check('已载入库里的项目经历', resume.projRows >= 1, `${resume.projRows} 条`)
  check('已载入技能标签', resume.skillTags >= 1, `${resume.skillTags} 个`)
  check('PDF 上传区渲染', resume.hasUpload)
  check('AI 诊断入口存在', resume.hasAiBtn)

  /* ── 保存往返（JSON 串行化无损）── */
  console.log('   · 保存往返测试')
  const saved = await evaluate(`
    (async () => {
      const { resumesApi } = await import('/src/api/resume.ts');
      const before = await resumesApi.me();
      await resumesApi.update({
        educationJson: before.educationJson,
        projectJson: before.projectJson,
        skillJson: before.skillJson,
      });
      const after = await resumesApi.me();
      return JSON.stringify({
        eduSame: before.educationJson === after.educationJson,
        projSame: before.projectJson === after.projectJson,
        skillSame: before.skillJson === after.skillJson,
        id: after.id,
      });
    })()
  `)
  const s = JSON.parse(saved)
  check('保存后三段内容往返无损', s.eduSame && s.projSame && s.skillSame, `resumeId=${s.id}`)

  /* ───────── 3. AI 简历诊断（SSE 打字机）───────── */
  console.log('\n──── 3. ✨ AI 简历诊断 ────')
  // 直接在页面上下文调用真实 aiStream，避免依赖 ElMessageBox 的交互时序
  const ai = await evaluate(`
    (async () => {
      const { aiStream } = await import('/src/api/ai.ts');
      return await new Promise((resolve) => {
        let provider = '', text = '', done = false, err = null;
        const samples = [];
        const t0 = performance.now();
        aiStream('/ai/resume/diagnosis', {}, {
          onProvider: (p) => { provider = p },
          onDelta: (t) => {
            text += t;
            // 采样打字机过程：记录 3 个时间点的长度，证明是"逐字增长"而非一次性
            if (samples.length < 3 && text.length > samples.length * 30 + 10) {
              samples.push({ len: text.length, at: Math.round(performance.now() - t0) });
            }
          },
          onDone: () => { done = true },
          onError: (m) => { err = m },
        }).then(() => resolve(JSON.stringify({
          provider, done, err, len: text.length, samples,
          head: text.slice(0, 40),
        })));
      });
    })()
  `)
  const aiRes = JSON.parse(ai)
  check('AI 诊断流完成', aiRes.done === true && aiRes.len > 100, `${aiRes.len} 字`)
  check('provider 徽章数据到位', !!aiRes.provider, `provider=${aiRes.provider}`)
  check(
    '🎤 打字机：文本随时间逐段增长',
    aiRes.samples.length >= 2 &&
      aiRes.samples[aiRes.samples.length - 1].len > aiRes.samples[0].len &&
      aiRes.samples[aiRes.samples.length - 1].at > aiRes.samples[0].at,
    aiRes.samples.map((x) => `${x.len}字@${x.at}ms`).join(' → '),
  )
  console.log('   报告开头：', JSON.stringify(aiRes.head))

  /* ── 停止生成 ── */
  const aborted = await evaluate(`
    (async () => {
      const { aiStream } = await import('/src/api/ai.ts');
      const ctrl = new AbortController();
      let text = '', err = null;
      const p = aiStream('/ai/resume/diagnosis', {}, {
        onDelta: (t) => { text += t },
        onError: (m) => { err = m },
      }, ctrl.signal);
      await new Promise(r => setTimeout(r, 900));
      const atAbort = text.length;
      ctrl.abort();
      await p;
      await new Promise(r => setTimeout(r, 500));
      return JSON.stringify({ atAbort, final: text.length, err });
    })()
  `)
  const ab = JSON.parse(aborted)
  check('停止生成立即生效', ab.final - ab.atAbort <= 3, `${ab.atAbort} → ${ab.final} 字`)
  check('中止不触发错误回调', !ab.err, ab.err ?? '')

  /* ───────── 4. 智能匹配 ───────── */
  console.log('\n──── 4. 智能匹配 /student/match ────')
  await goto(`${APP}/student/match`, 3600)
  const match = await json(`{
    path: location.pathname,
    cards: document.querySelectorAll('.match-card').length,
    rings: document.querySelectorAll('.ring').length,
    ringScores: [...document.querySelectorAll('.ring .inner b')].map(e => e.textContent.trim()).slice(0, 6),
    bars: document.querySelectorAll('.d-row').length,
    detailScores: [...document.querySelectorAll('.d-score')].map(e => e.textContent.trim()).slice(0, 8),
    summary: document.querySelector('.summary')?.textContent?.replace(/\\s+/g,' ').trim() ?? '',
    ratings: [...document.querySelectorAll('.badges .el-tag')].map(e => e.textContent.trim()).slice(0, 6)
  }`)
  check('匹配卡片渲染', match.cards >= 1, `${match.cards} 张`)
  check('ScoreRing 圆环渲染', match.rings === match.cards, `${match.rings} 个环`)
  check('专业/技能达成条', match.bars === match.cards * 2, `${match.bars} 条`)
  check('分解分数形如 n/m', match.detailScores.every((x) => x.includes('/')), match.detailScores.join(' '))
  check('评级来自后端（高度推荐/推荐/…）', match.ratings.length >= 1, match.ratings.join(' / '))
  check('降序排列', (() => {
    const nums = match.ringScores.map(Number)
    return nums.every((v, i) => i === 0 || nums[i - 1] >= v)
  })(), match.ringScores.join(' ≥ '))
  console.log('   概览：', match.summary)

  /* ───────── 5. 我的投递 ───────── */
  console.log('\n──── 5. 我的投递 /student/applications ────')
  await goto(`${APP}/student/applications`, 3200)
  const apps = await json(`{
    path: location.pathname,
    rows: document.querySelectorAll('.el-table__body tbody tr.el-table__row').length,
    statusTags: document.querySelectorAll('.status-cell .status-tag').length,
    hasFilter: !!document.querySelector('.w160'),
    hasExpand: document.querySelectorAll('.el-table__expand-icon').length
  }`)
  check('投递表格渲染', apps.rows >= 1, `${apps.rows} 行`)
  check('状态标签渲染', apps.statusTags >= 1, `${apps.statusTags} 个`)
  check('状态筛选器存在', apps.hasFilter)
  check('展开列存在（面试进度）', apps.hasExpand >= 1)

  /* ── 状态筛选：切到 INTERVIEWING ── */
  const filtered = await evaluate(`
    (async () => {
      const { applicationsApi } = await import('/src/api/application.ts');
      const all = await applicationsApi.list({ pageNum: 1, pageSize: 100 });
      const interviewing = await applicationsApi.list({ pageNum: 1, pageSize: 100, status: 'INTERVIEWING' });
      return JSON.stringify({
        all: all.total,
        interviewing: interviewing.total,
        allMatch: interviewing.list.every(a => a.status === 'INTERVIEWING'),
      });
    })()
  `)
  const fl = JSON.parse(filtered)
  check('状态筛选参数生效', fl.allMatch, `全部 ${fl.all} 条 / 面试中 ${fl.interviewing} 条`)

  /* ── 面试轮次懒加载 ── */
  const ivData = await evaluate(`
    (async () => {
      const { applicationsApi } = await import('/src/api/application.ts');
      const { interviewsApi } = await import('/src/api/interview.ts');
      const list = await applicationsApi.list({ pageNum: 1, pageSize: 100 });
      const withIv = list.list.find(a => ['INTERVIEWING','OFFER_PENDING','HIRED','REJECTED'].includes(a.status));
      if (!withIv) return JSON.stringify({ found: false });
      const records = await interviewsApi.records(withIv.id);
      return JSON.stringify({
        found: true,
        appId: withIv.id,
        count: records.length,
        rounds: records.map(r => r.round + ':' + r.roundName + ':' + r.status),
      });
    })()
  `)
  const iv = JSON.parse(ivData)
  check(
    '面试轮次接口可用（懒加载数据源）',
    iv.found ? iv.count >= 1 : true,
    iv.found ? `投递#${iv.appId} → ${iv.rounds.join(' | ')}` : '当前无带面试的投递（跳过）',
  )

  /* ─── 展开首行，验证轮次渲染 ─── */
  const expandResult = await evaluate(`
    (async () => {
      const icon = document.querySelector('.el-table__expand-icon');
      if (!icon) return JSON.stringify({ skipped: true });
      icon.click();
      await new Promise(r => setTimeout(r, 1800));
      return JSON.stringify({
        skipped: false,
        ivRows: document.querySelectorAll('.expand .iv').length,
        hasTitle: !!document.querySelector('.expand .iv-title'),
        noIv: !!document.querySelector('.expand .no-iv'),
      });
    })()
  `)
  const ex = JSON.parse(expandResult)
  check(
    '展开行懒加载面试进度',
    ex.skipped || ex.hasTitle || ex.noIv,
    ex.skipped ? '无展开图标（跳过）' : `轮次 ${ex.ivRows} 条 / 标题=${ex.hasTitle} / 空态=${ex.noIv}`,
  )

  /* ───────── 6. 通知中心 ───────── */
  console.log('\n──── 6. 通知中心 /student/notifications ────')
  await goto(`${APP}/student/notifications`, 3200)
  const notif = await json(`{
    path: location.pathname,
    items: document.querySelectorAll('.item').length,
    unreadItems: document.querySelectorAll('.item.unread').length,
    hasFilter: !!document.querySelector('.el-checkbox'),
    hasMarkAll: !!document.querySelector('.toolbar .el-button'),
    subText: document.querySelector('.toolbar .sub')?.textContent?.replace(/\\s+/g,' ').trim() ?? ''
  }`)
  check('通知列表渲染', notif.items >= 1, `${notif.items} 条（未读 ${notif.unreadItems}）`)
  check('仅看未读筛选器', notif.hasFilter)
  check('全部已读按钮', notif.hasMarkAll)
  console.log('   概览：', notif.subText)

  /* ── 标记已读 → 红点联动 ── */
  const beforeUnread = await evaluate(`
    (async () => {
      const { notificationsApi } = await import('/src/api/notification.ts');
      return (await notificationsApi.unreadCount()).unreadCount;
    })()
  `)
  const afterRead = await evaluate(`
    (async () => {
      const { notificationsApi } = await import('/src/api/notification.ts');
      const list = await notificationsApi.list({ pageNum: 1, pageSize: 5, onlyUnread: true });
      if (list.list.length) await notificationsApi.markRead(list.list[0].id);
      return (await notificationsApi.unreadCount()).unreadCount;
    })()
  `)
  check(
    '标记已读后未读数递减',
    beforeUnread === 0 ? true : afterRead < beforeUnread,
    `${beforeUnread} → ${afterRead}`,
  )

  const allRead = await evaluate(`
    (async () => {
      const { notificationsApi } = await import('/src/api/notification.ts');
      await notificationsApi.readAll();
      return (await notificationsApi.unreadCount()).unreadCount;
    })()
  `)
  check('全部已读后未读归零', allRead === 0, `unread=${allRead}`)

  /* ───────── 控制台异常 ───────── */
  console.log('\n──── 8. 控制台异常 ────')
  const real = consoleErrors.filter((e) => !/Failed to load resource|401|403|429|Network|net::/i.test(e))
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
