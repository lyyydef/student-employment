/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
const assert = require('node:assert/strict')
const http = require('node:http')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const { setTimeout: sleep } = require('node:timers/promises')

const [backend, port, web, output, speed, mode] = process.argv.slice(2)
assert.match(backend, /^http:\/\/127\.0\.0\.1:\d+$/)
const base = 'http://127.0.0.1:' + port
const headed = mode === 'headed'
const evidence = path.join(output, 'evidence')
fs.mkdirSync(evidence)
const playwright = process.env.CAMPUS_QA_PLAYWRIGHT || path.join(os.homedir(),
  '.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright')
const chrome = process.env.CAMPUS_QA_CHROME || [
  process.env.ProgramFiles, process.env['ProgramFiles(x86)'], process.env.LOCALAPPDATA,
].filter(Boolean).map(folder => path.join(folder,'Google/Chrome/Application/chrome.exe')).find(file => fs.existsSync(file))
let chromium, devices
try { ({ chromium, devices } = require(fs.existsSync(playwright) ? playwright : 'playwright')) }
catch {
  console.error('找不到 Playwright。可用 CAMPUS_QA_PLAYWRIGHT 指向已安装的 Playwright。')
  process.exit(2)
}

const contentTypes = {
  '.html':'text/html; charset=utf-8', '.css':'text/css', '.js':'application/javascript',
  '.svg':'image/svg+xml', '.webp':'image/webp', '.png':'image/png', '.jpg':'image/jpeg', '.woff2':'font/woff2',
}
const server = http.createServer((req, res) => {
  const url = new URL(req.url, base)
  if (url.pathname.startsWith('/api/')) {
    // Pin the target to the freshly started loopback backend.
    const upstream = http.request(backend + url.pathname + url.search, { method:req.method, headers:req.headers }, reply => {
      res.writeHead(reply.statusCode, reply.headers)
      reply.on('error', () => res.destroy())
      reply.pipe(res)
    })
    upstream.on('error', () => res.destroy())
    req.on('error', () => upstream.destroy())
    res.on('close', () => upstream.destroy())
    req.pipe(upstream)
    return
  }
  const asset = path.resolve(web, '.' + decodeURIComponent(url.pathname))
  if (asset !== web && !asset.startsWith(web + path.sep)) return res.writeHead(404).end()
  const target = path.extname(asset) ? asset : path.join(web,'index.html')
  const file = fs.createReadStream(target)
  file.once('open', () => {
    res.setHeader('Content-Type', contentTypes[path.extname(target)] || 'application/octet-stream')
    file.pipe(res)
  })
  file.once('error', () => res.writeHead(404).end())
})

const upgraded = new Set()
server.on('upgrade', (req, socket, first) => {
  if (!req.url.startsWith('/ws/notification?')) return socket.destroy()
  upgraded.add(socket)
  const upstream = http.request(backend + req.url, { headers:req.headers })
  socket.on('error', () => socket.destroy())
  upstream.on('response', () => socket.destroy())
  upstream.on('error', () => socket.destroy())
  socket.on('close', () => { upgraded.delete(socket); upstream.destroy() })
  upstream.on('upgrade', (reply, tunnel, last) => {
    // Switching accounts can close either end while a notification is in flight.
    tunnel.on('error', () => tunnel.destroy())
    if (socket.destroyed) return tunnel.destroy()
    socket.on('close', () => tunnel.destroy())
    tunnel.on('close', () => socket.destroy())
    socket.write('HTTP/1.1 101 Switching Protocols\r\n' +
      Object.entries(reply.headers).map(([key,value]) => key + ': ' + value).join('\r\n') + '\r\n\r\n')
    if (first.length) tunnel.write(first)
    if (last.length) socket.write(last)
    socket.pipe(tunnel).pipe(socket)
  })
  upstream.end()
})

const results = []
const cases = []
let browser, page, current
const student = 'student1'
const company = 'company2'
const admin = 'admin'
const title = '浏览器测试 Java 实习岗'
const secondTitle = '浏览器测试批量运营岗'
const eventTitle = '浏览器测试校招宣讲'
let jobId, secondJobId, eventId, applied, candidateViewed, firstInterviewConfirmed
const routes = {
  student:[['dashboard','学生工作台'],['match','智能匹配'],['applications','我的投递'],['events','我的活动']],
  enterprise:[['dashboard','企业工作台'],['candidates','候选人管理'],['interviews','面试管理'],['offers','Offer 管理']],
  admin:[['dashboard','数据看板'],['companies','企业审核'],['users','用户管理'],['events','活动审核']],
}

function renderBanner(startText) {
  const update = value => {
    if (!document.body) return
    let panel = document.querySelector('[data-qa-banner]')
    if (!panel) {
      panel = document.createElement('div')
      panel.dataset.qaBanner = 'true'
      panel.setAttribute('aria-hidden','true')
      panel.style.cssText = 'position:fixed;z-index:2147483647;bottom:64px;left:12px;right:auto;max-width:min(490px,calc(100% - 24px));background:#102337;color:#fff;padding:11px 15px;border:1px solid #bbec75;border-radius:12px;box-shadow:0 8px 24px #13243855;font:600 13px/1.5 sans-serif;pointer-events:none;overflow-wrap:anywhere'
      document.body.append(panel)
    }
    panel.textContent = value
  }
  window.addEventListener('campus-qa-step', event => update(event.detail))
  document.addEventListener('DOMContentLoaded', () => update(sessionStorage.getItem('campus-qa-step') || startText), { once:true })
}

async function action(text) {
  const label = '[' + (results.length + 1) + '/' + cases.length + '] ' + current.title + ' · ' + text
  console.log(label)
  await page.evaluate(label => {
    sessionStorage.setItem('campus-qa-step',label)
    window.dispatchEvent(new CustomEvent('campus-qa-step',{ detail:label }))
  }, label)
}
async function openView(route, step) {
  await page.goto(base + route)
  await action(step)
}
const button = title => page.getByRole('button', { name:title, exact:true })
const row = value => page.getByRole('row').filter({ hasText:value }).first()
async function login(username, area) {
  if (page.url().startsWith(base + '/')) await page.evaluate(() => localStorage.clear())
  await openView('/login', '输入隔离环境账号')
  await page.locator('input[autocomplete=username]').fill(username)
  await page.locator('input[autocomplete=current-password]').fill('123456')
  await button('登录').click()
  await page.waitForURL(value => value.pathname.startsWith('/' + area + '/'))
  assert(await page.evaluate(() => localStorage.getItem('accessToken')))
}
function response(method, pathname) {
  const pending = page.waitForResponse(reply => reply.request().method() === method &&
    (typeof pathname === 'string' ? new URL(reply.url()).pathname === pathname : pathname.test(new URL(reply.url()).pathname)))
  void pending.catch(() => {})
  return pending
}
async function success(pending) {
  const reply = await pending
  const payload = await reply.json()
  assert.equal(reply.status(),200,payload.message)
  assert.equal(payload.code,200,payload.message)
  return payload.data
}
function add(title, run, { needs, mobile } = {}) {
  cases.push({ title, run, needs, mobile })
}
function future(days = 4) {
  return new Date(Date.now() + days * 86400000 + 8 * 3600000).toISOString().slice(0,10) + 'T14:00'
}
async function enterDate(input, days) {
  await input.fill(future(days).replace('T',' ') + ':00')
  await input.press('Enter')
}

add('访客 · 首页、职位搜索、详情和校招日历', async () => {
  await openView('/', '查看首页与平台公告')
  await page.getByRole('heading',{name:'平台公告'}).waitFor()
  await page.getByRole('navigation',{name:'网站导航'}).getByText('职位大厅',{exact:true}).click()
  await page.waitForURL(base + '/jobs')
  await action('搜索开发岗位')
  await page.locator('input').first().fill('Java')
  const search = response('GET','/api/v1/jobs')
  await button('搜索').click()
  const found = await success(search)
  assert(found.list.length > 0)
  await page.locator('.pager').getByText(/12\s*条\/页/,{exact:true}).click()
  const resized = page.waitForResponse(reply => {
    const url = new URL(reply.url())
    return url.pathname === '/api/v1/jobs' && url.searchParams.get('pageSize') === '20'
  })
  await page.getByRole('option',{name:/20\s*条\/页/}).click()
  const resizedReply = await resized
  assert.equal(new URL(resizedReply.url()).searchParams.get('pageNum'),'1')
  await success(Promise.resolve(resizedReply))
  await page.getByText(found.list[0].title,{exact:true}).first().click()
  await page.waitForURL(new RegExp('/jobs/' + found.list[0].id + '$'))
  await openView('/events', '打开校招日历')
  await page.getByText('校招日历',{exact:true}).first().waitFor()
})

add('访客 · 帮助搜索与登录回跳', async () => {
  await openView('/help#resume-pdf', '查找 PDF 简历使用步骤')
  await page.getByRole('searchbox',{name:'搜索帮助'}).fill('上传 PDF')
  const guide = page.locator('#resume-pdf[open]')
  await guide.waitFor()
  await guide.getByRole('link',{name:'打开相关页面'}).click()
  await page.waitForURL(url => url.pathname==='/login' && url.searchParams.get('redirect')==='/student/resume')
})

add('学生 · 编辑并保存简历', async () => {
  await login(student,'student')
  await openView('/student/resume', '打开简历编辑抽屉')
  await button('编辑').first().click()
  const intent = page.getByPlaceholder('Java 开发工程师 / 后端开发',{exact:true})
  await intent.fill('自动化测试 · Java 后端')
  const saved = response('PUT',/^\/api\/v1\/resumes\/\d+$/)
  await button('保存').click()
  assert.equal((await success(saved)).intention,'自动化测试 · Java 后端')
  await page.reload()
  await page.getByText('自动化测试 · Java 后端',{exact:true}).first().waitFor()
})

add('学生 · AI 助手查找 PDF 功能入口', async () => {
  await login(student,'student')
  await openView('/student/resume', '打开助手并发送问题')
  await page.locator('.ai-fab').click()
  await page.locator('.ai-input').fill('怎么上传 PDF 并使用 AI 填入？')
  await button('发送').click()
  const answer = page.locator('.ai-msg.assistant')
  await answer.getByText(/核对完点抽屉底部/).waitFor({timeout:30000})
  assert.match(await answer.innerText(),/上传 PDF、下载附件与 AI 填入/)
})

add('学生 · 上传 PDF 并验证 AI 填入', async () => {
  await login(student,'student')
  await openView('/student/resume', '上传含文字层的合成 PDF')
  await button('编辑').first().click()
  const upload = response('POST','/api/v1/files/upload')
  await page.locator('input[type=file]').setInputFiles({name:'qa-resume.pdf',mimeType:'application/pdf',buffer:fixturePdf()})
  await success(upload)
  await action('点击 AI 填入并检查结果')
  const fill = response('POST',/^\/api\/v1\/ai\/resume\/fill\/\d+$/)
  const intention = page.getByPlaceholder('Java 开发工程师 / 后端开发',{exact:true})
  const originalIntention = await intention.inputValue()
  await button('AI 填入').first().click()
  const reply = await fill
  const payload = await reply.json()
  assert.equal(reply.status(),503,payload.message)
  assert.equal(payload.code,503)
  assert.match(payload.message,/没有可用的简历识别模型.*手动填写/)
  await page.getByText(payload.message,{exact:true}).first().waitFor()
  assert.equal(await intention.inputValue(),originalIntention)
  await page.getByTitle('qa-resume.pdf',{exact:true}).waitFor()
  await sleep(260)
  return 'Mock 下提示模型不可用，附件和已编辑字段正常保留'
})

add('学生 · 删除一个同名 PDF 并刷新验证', async () => {
  await login(student,'student')
  await openView('/student/resume','上传两份同名附件以核对删除对象')
  await button('编辑').first().click()
  const name = 'qa-duplicate.pdf'
  const editor = page.getByRole('dialog',{name:'编辑简历',exact:true})
  const remove = editor.getByRole('button',{name:'删除附件 ' + name,exact:true})
  let latest
  for (let i=0; i<2; i++) {
    const upload = response('POST','/api/v1/files/upload')
    await editor.locator('input[type=file]').setInputFiles({name,mimeType:'application/pdf',buffer:fixturePdf()})
    latest = await success(upload)
  }
  await remove.nth(1).waitFor()
  await remove.first().click()
  await page.locator('.el-message-box').getByRole('button',{name:'取消',exact:true}).click()
  assert.equal(await remove.count(),2)
  await action('确认删除其中一份同名附件')
  await remove.first().click()
  const deletion = response('DELETE','/api/v1/files/' + latest.id)
  await button('确认删除').click()
  await success(deletion)
  await remove.nth(1).waitFor({state:'detached'})
  await page.reload()
  await button('编辑').first().click()
  await remove.waitFor()
  assert.equal(await remove.count(),1)
  return '取消保留两份，确认仅删除所选文件，刷新后仍剩另一份'
})

add('学生 · 直接用 PDF 新建简历', async () => {
  await login(student,'student')
  await openView('/student/resume','新建简历并选择 PDF')
  await button('新建简历').click()
  const fileName = 'qa-direct-resume.pdf'
  await page.getByRole('dialog',{name:'新建简历',exact:true}).locator('input[type=file]')
    .setInputFiles({name:fileName,mimeType:'application/pdf',buffer:fixturePdf()})
  const created = response('POST','/api/v1/files/resume')
  await button('上传并创建').click()
  const resume = await success(created)
  assert.equal(resume.title,'qa-direct-resume')
  assert.equal(resume.attachments[0].fileName,fileName)
  await page.getByRole('dialog',{name:'新建简历',exact:true}).waitFor({state:'hidden'})
  await page.reload()
  await page.locator('.resume-list').getByText(resume.title,{exact:true}).click()
  await page.locator('.resume-detail').getByTitle(fileName,{exact:true}).waitFor()
  return '文件名自动用作标题，留空结构化字段也能建档'
})

add('企业 · 发布测试职位', async () => {
  await login(company,'enterprise')
  await openView('/enterprise/jobs', '从职位管理打开发布表单')
  const ids = []
  for (const jobTitle of [title, secondTitle]) {
    await button('发布职位').first().click()
    await page.getByPlaceholder(/Java 后端开发工程师/).fill(jobTitle)
    await page.getByPlaceholder(/岗位职责/).fill('负责本地校园项目的 Java 接口和自动化测试。')
    await page.getByPlaceholder(/任职要求/).fill('熟悉 Java、Spring Boot 和 MySQL。')
    const create = response('POST','/api/v1/jobs')
    await button('发布并提交审核').click()
    ids.push((await success(create)).id)
    await page.waitForURL(base + '/enterprise/jobs')
    await row(jobTitle).waitFor()
  }
  assert(ids.every(Boolean))
  ;[jobId, secondJobId] = ids
})

add('管理员 · 批量审核两个职位并确认公开', async () => {
  await login(admin,'admin')
  await openView('/admin/jobs', '定位并通过刚才提交的职位')
  await row(title).waitFor()
  await button('批量编辑').click()
  await button('选中待审核').click()
  await button('批量通过（2）').click()
  const responses = [jobId,secondJobId].map(id => response('PUT','/api/v1/admin/jobs/' + id + '/audit'))
  await button('确认批量通过').click()
  await Promise.all(responses.map(success))
  for (const [id,jobTitle] of [[jobId,title],[secondJobId,secondTitle]]) {
    await openView('/jobs/' + id,'检查审核通过后的公开详情')
    await page.getByRole('heading',{name:jobTitle,exact:true}).waitFor()
  }
}, { needs:() => jobId })

add('企业 · 批量停止招聘及重新开放', async () => {
  await login(company,'enterprise')
  await openView('/enterprise/jobs','勾选批量运营测试职位')
  await row(secondTitle).waitFor()
  await button('批量编辑').click()
  await row(secondTitle).locator('label.el-checkbox').click()
  await button('批量停止招聘（1）').click()
  const stopped = response('PUT','/api/v1/jobs/' + secondJobId + '/close')
  await button('确认批量停止招聘').click()
  assert.equal((await success(stopped)).auditStatus,'CLOSED')
  await row(secondTitle).getByText('已停止招聘',{exact:true}).first().waitFor()
  await button('选中已停止').click()
  await button('批量重新开放（1）').click()
  const reopened = response('PUT','/api/v1/jobs/' + secondJobId + '/reopen')
  await button('确认批量重新开放').click()
  assert.equal((await success(reopened)).auditStatus,'PENDING')
}, { needs:() => secondJobId })

add('学生 · 投递已审核职位并查看进度', async () => {
  await login(student,'student')
  await openView('/student/jobs/' + jobId,'用默认简历投递')
  const apply = response('POST','/api/v1/applications')
  await button('立即投递').click()
  assert((await success(apply)).id)
  await button('已投递 · 查看进度').click()
  await page.waitForURL(base + '/student/applications')
  await row(title).waitFor()
  applied = true
}, { needs:() => jobId })

add('企业 · 查看候选人和投递简历', async () => {
  await login(company,'enterprise')
  await openView('/enterprise/candidates','打开候选人的投递快照')
  const candidate = row(title)
  await candidate.getByRole('button',{name:'查看简历',exact:true}).click()
  await page.getByRole('dialog',{name:/简历/}).waitFor()
  await page.getByRole('dialog',{name:/简历/}).getByText(/Java/, {exact:false}).first().waitFor()
  candidateViewed = true
}, { needs:() => applied })

add('面试 · 企业发出邀约、学生确认参加', async () => {
  await login(company,'enterprise')
  await openView('/enterprise/candidates','向已查看的候选人发出面试邀约')
  await row(title).getByRole('button',{name:'邀请面试',exact:true}).click()
  const invite = page.getByRole('dialog',{name:/发起面试邀约/})
  await enterDate(invite.getByPlaceholder('选择日期时间'),4)
  await invite.getByPlaceholder(/腾讯会议/).fill('本地测试会议室')
  const submitted = response('POST',/^\/api\/v1\/interviews\/\d+\/invite$/)
  await button('发送邀约').click()
  const item = await success(submitted)
  assert.equal(item.status,'PENDING_CONFIRM')
  await login(student,'student')
  await openView('/student/applications','展开投递进度，确认参加初面')
  await row(title).locator('.el-table__expand-icon').click()
  const confirm = response('PUT','/api/v1/interviews/' + item.id + '/confirm')
  const refreshed = response('GET','/api/v1/applications')
  await button('确认参加').click()
  assert.equal((await success(confirm)).status,'CONFIRMED')
  firstInterviewConfirmed = true
  await success(refreshed)
  await page.locator('.table .el-loading-mask').first().waitFor({state:'hidden'})
  assert.equal(await page.getByText(/暂无面试记录/).count(),0,
    '后端已确认初面，但列表刷新后，展开区错误显示「暂无面试记录」')
  await page.getByText(/已于.+确认/).first().waitFor()
  await action('再次刷新并核对已展开的初面记录')
  const records = response('GET','/api/v1/interviews/records/' + item.applicationId)
  await button('刷新').click()
  const rounds = await success(records)
  assert.equal(rounds.find(round => round.id === item.id)?.status,'CONFIRMED')
  await page.getByText(/已于.+确认/).first().waitFor()
  assert.equal(await page.getByText(/暂无面试记录/).count(),0)
  await login(company,'enterprise')
  await openView('/enterprise/interviews','刷新企业面试列表与已展开轮次')
  await row(title).locator('.el-table__expand-icon').click()
  await button('反馈结果').waitFor()
  const companyRecords = response('GET','/api/v1/interviews/records/' + item.applicationId)
  await button('刷新').click()
  assert.equal((await success(companyRecords))[0].status,'CONFIRMED')
  await button('反馈结果').waitFor()
  return '学生和企业页面手动刷新后，展开区继续显示确认记录'
}, { needs:() => candidateViewed })

add('录用 · 三轮面试通过、生成 Offer、学生接受', async () => {
  for (let round=1; round<=3; round++) {
    await login(company,'enterprise')
    await openView('/enterprise/interviews','填写第 ' + round + ' 轮面试反馈')
    await row(title).locator('.el-table__expand-icon').click()
    await button('反馈结果').click()
    if (round > 1) await page.getByText('隔离环境第 ' + (round - 1) + ' 轮评价',{exact:true}).waitFor()
    await page.getByLabel('本轮评价').fill('隔离环境第 ' + round + ' 轮评价')
    if (round<3) await enterDate(page.getByPlaceholder('选择下一轮面试时间'),4+round*2)
    const feedback = response('PUT',/^\/api\/v1\/interviews\/\d+\/feedback$/)
    await button('提交反馈').click()
    assert.equal((await success(feedback)).status,'PASSED')
    await login(student,'student')
    await openView('/student/applications',round<3 ? '确认下一轮面试' : '确认接受 Offer')
    if (round<3) {
      await row(title).locator('.el-table__expand-icon').click()
      const confirm = response('PUT',/^\/api\/v1\/interviews\/\d+\/confirm$/)
      await button('确认参加').click()
      assert.equal((await success(confirm)).status,'CONFIRMED')
    } else {
      await row(title).getByRole('button',{name:'接受',exact:true}).click()
      const accept = response('PUT',/^\/api\/v1\/applications\/\d+\/offer\/confirm$/)
      await button('确认接受').click()
      assert.equal((await success(accept)).status,'HIRED')
      await row(title).getByText('已录用',{exact:true}).waitFor()
    }
  }
}, { needs:() => firstInterviewConfirmed })

add('录用与淘汰 · 继续投递其他岗位、填写原因并保留面试历史', async () => {
  await login(admin,'admin')
  await action('重新审核已申请开放的第二个岗位')
  const auditor = await page.evaluate(() => localStorage.getItem('accessToken'))
  const approval = await page.request.put(base + '/api/v1/admin/jobs/' + secondJobId + '/audit', {
    data:{ approved:true }, headers:{ Authorization:'Bearer ' + auditor },
  })
  const approvalResult = await approval.json()
  assert.equal(approvalResult.code,200,approvalResult.message)
  await login(student,'student')
  const token = await page.evaluate(() => localStorage.getItem('accessToken'))
  const repeat = await page.request.post(base + '/api/v1/applications', {
    data:{ jobId }, headers:{ Authorization:'Bearer ' + token },
  })
  assert.equal((await repeat.json()).message,'该职位已有进行中或已录用的投递，不可重复投递')
  await action('接受 Offer 后继续投递另一岗位')
  const second = await page.request.post(base + '/api/v1/applications', {
    data:{ jobId:secondJobId }, headers:{ Authorization:'Bearer ' + token },
  })
  const secondResult = await second.json()
  assert.equal(secondResult.code,200,secondResult.message)
  assert(secondResult.data.id)
  await login(company,'enterprise')
  await openView('/enterprise/candidates','为另一岗位发送初试邀约')
  await row(secondTitle).getByRole('button',{name:'查看简历',exact:true}).click()
  const opened = page.getByRole('dialog',{name:/简历/})
  await opened.locator('.el-dialog__headerbtn').click()
  await opened.waitFor({state:'hidden'})
  await row(secondTitle).getByRole('button',{name:'邀请面试',exact:true}).click()
  const invite = page.getByRole('dialog',{name:/发起面试邀约/})
  await enterDate(invite.getByPlaceholder('选择日期时间'),4)
  let pending = response('POST',/^\/api\/v1\/interviews\/\d+\/invite$/)
  await button('发送邀约').click()
  await success(pending)
  await login(student,'student')
  await openView('/student/applications','学生确认参加第二个岗位的面试')
  await row(secondTitle).locator('.el-table__expand-icon').click()
  pending = response('PUT',/^\/api\/v1\/interviews\/\d+\/confirm$/)
  await page.locator('.el-table__expanded-cell').getByRole('button',{name:'确认参加',exact:true}).click()
  await success(pending)
  await login(company,'enterprise')
  await openView('/enterprise/interviews','企业使用模板填写淘汰原因')
  await row(secondTitle).locator('.el-table__expand-icon').click()
  await button('反馈结果').click()
  const dialog = page.getByRole('dialog',{name:/面试反馈/})
  await dialog.getByText('淘汰',{exact:true}).click()
  const note = '目前的技能或项目经验与岗位要求有差距。'
  await dialog.getByRole('button',{name:note,exact:true}).click()
  pending = response('PUT',/^\/api\/v1\/interviews\/\d+\/feedback$/)
  await dialog.getByRole('button',{name:'提交反馈'}).click()
  assert.equal((await success(pending)).rejectionNote,note)
  await page.getByText('已结束',{exact:true}).click()
  await row(secondTitle).locator('.el-table__expand-icon').click()
  await page.getByText('淘汰原因 · ' + note,{exact:true}).waitFor()
  await login(student,'student')
  await openView('/student/applications','学生查看淘汰原因')
  await row(secondTitle).locator('.el-table__expand-icon').click()
  await page.getByText('未通过原因 · ' + note,{exact:true}).waitFor()
}, { needs:() => firstInterviewConfirmed && secondJobId })

add('学生 · 多轮模拟面试与练习报告', async () => {
  await login(student,'student')
  await openView('/student/applications','选择岗位并进行模拟面试')
  await row(title).getByRole('button',{name:'练面试',exact:true}).click()
  const dialog = page.getByRole('dialog',{name:/面试练习/})
  await dialog.getByRole('button',{name:'开始练习'}).click()
  const answer = dialog.getByLabel('练习回答')
  await answer.waitFor({timeout:30000})
  await answer.fill('我用 Excel 和 SQL 整理原始数据，保存校验记录并与团队核对报表。')
  await dialog.getByRole('button',{name:'提交回答并追问'}).click()
  await dialog.getByText('第 2 / 5 题',{exact:true}).waitFor({timeout:30000})
  await answer.fill('我独立核对了日期范围和去重规则，并在发布前抽样复核。')
  await dialog.getByRole('button',{name:'结束并生成报告'}).click()
  await dialog.getByRole('heading',{name:'练习报告'}).waitFor({timeout:30000})
  await dialog.getByText('本机练习历史（1）',{exact:true}).waitFor()
}, { needs:() => applied })

add('学生 · 查看并处理通知', async () => {
  await login(student,'student')
  await openView('/student/notifications','标记站内通知已读')
  await button('批量编辑').click()
  await page.locator('.item.unread label.el-checkbox').first().click()
  await button('批量标为已读（1）').click()
  const selected = response('PUT',/^\/api\/v1\/notifications\/\d+\/read$/)
  await button('确认批量标为已读').click()
  await success(selected)
  await button('退出批量编辑').click()
  const unread = button('全部已读')
  await unread.waitFor()
  const mark = response('PUT','/api/v1/notifications/read-all')
  await unread.click()
  const confirm = page.getByRole('dialog').getByRole('button',{name:/确认|确定/})
  if (await confirm.count()) await confirm.click()
  await success(mark)
  await page.getByText('已全部标记为已读',{exact:true}).first().waitFor()
}, { needs:() => candidateViewed })

add('校招活动 · 企业提交、管理员通过、学生报名', async () => {
  await login(company,'enterprise')
  await openView('/enterprise/events','企业新建校招宣讲')
  await button('新建活动').click()
  const draft = page.getByRole('dialog',{name:'新建活动'})
  await draft.getByLabel('活动标题').fill(eventTitle)
  await draft.locator('input[type=datetime-local]').fill(future())
  await draft.getByLabel('举办地点或线上平台').fill('测试报告厅')
  await draft.getByLabel('活动介绍').fill('隔离环境的活动报名自动化用例。')
  const submit = response('POST','/api/v1/company/recruiting-events')
  await button('提交审核').click()
  await success(submit)
  await login(admin,'admin')
  await openView('/admin/events','审核通过活动')
  await row(eventTitle).waitFor()
  await button('批量编辑').click()
  await button('选中待审核').click()
  await button('批量通过（1）').click()
  const review = response('PUT',/^\/api\/v1\/admin\/recruiting-events\/\d+\/review$/)
  await button('确认批量通过').click()
  const reviewReply = await review
  await success(Promise.resolve(reviewReply))
  eventId = new URL(reviewReply.url()).pathname.split('/').at(-2)
  await login(student,'student')
  await openView('/events/' + eventId,'学生报名并核对报名状态')
  const enroll = response('PUT','/api/v1/student/recruiting-events/' + eventId + '/registration')
  await button('报名参加').click()
  await success(enroll)
  await button('取消报名').waitFor()
})

for (const [area, links] of Object.entries(routes)) {
  const username = {student,enterprise:company,admin}[area]
  const roleName = {student:'学生',enterprise:'企业',admin:'管理员'}[area]
  add(roleName + ' · 工作台功能入口', async () => {
    await login(username,area)
    for (const [route,label] of links) {
      const menuLabel = route==='dashboard' && area!=='admin' ? '工作台' : label
      const nav = page.locator('aside').getByText(menuLabel,{exact:true})
      await action('进入「' + label + '」')
      await nav.first().click()
      await page.waitForURL(base + '/' + area + '/' + route)
      assert.match(await page.title(), new RegExp(label))
    }
    return '验证 ' + links.map(entry => entry[1]).join('、') + ' 的导航与页面标题'
  })
}

add('管理员 · 调整分页和批量封禁、解封', async () => {
  await login(admin,'admin')
  await openView('/admin/users','设置每页 20 条')
  await page.locator('.pager').getByText(/10\s*条\/页/, {exact:true}).click()
  const sizeRequest = page.waitForResponse((reply) => {
    const url = new URL(reply.url())
    return reply.request().method() === 'GET' && url.pathname === '/api/v1/admin/users'
      && url.searchParams.get('pageSize') === '20'
  })
  await page.getByRole('option',{name:/20\s*条/}).click()
  const pageReply = await sizeRequest
  assert.equal(new URL(pageReply.url()).searchParams.get('pageNum'),'1')
  await success(Promise.resolve(pageReply))

  await button('批量编辑').click()
  const adminSelection = page.locator('label[aria-label="选择 admin"] input[type="checkbox"]')
  await adminSelection.waitFor({state:'attached'})
  assert(await adminSelection.isDisabled())
  await page.locator('label[aria-label="选择 student1"]').click()
  await page.getByText('当前页已选 1 个',{exact:true}).waitFor()
  await button('批量封禁（1）').click()
  await page.locator('.el-message-box').getByRole('button',{name:'取消',exact:true}).click()
  await row('student1').getByText('正常',{exact:true}).waitFor()
  await button('全选本页').click()
  await page.getByText('当前页已选 3 个',{exact:true}).waitFor()
  await action('一键选中正常账号并确认封禁')
  await button('选中正常').click()
  await button('批量封禁（3）').click()
  const ban = response('PUT','/api/v1/admin/users/batch-status')
  await button('确认批量封禁').click()
  assert.equal(await success(ban),3)
  await page.getByText('当前页已选 0 个',{exact:true}).waitFor()
  await row('student1').getByText('已封禁',{exact:true}).waitFor()

  await action('一键选中已封禁账号并恢复')
  await button('选中已封禁').click()
  await button('批量解封（3）').click()
  const restore = response('PUT','/api/v1/admin/users/batch-status')
  await button('确认批量解封').click()
  assert.equal(await success(restore),3)
  await row('student1').getByText('正常',{exact:true}).waitFor()
  return '分页请求使用 20 条，当前页批量更新 3 个账号，管理员未被选中'
})

add('管理员 · AI 网关模式切换', async () => {
  await login(admin,'admin')
  await openView('/admin/settings','切到固定 Mock 再恢复免费优先')
  await page.getByText('FREE_FIRST',{exact:true}).waitFor()
  const mimo = page.locator('.mode-card').filter({ hasText:'固定小米 MiMo' })
  await mimo.getByRole('button',{name:'未配置 Key'}).waitFor()
  assert(await mimo.getByRole('button',{name:'未配置 Key'}).isDisabled())
  const card = page.locator('.mode-card').filter({ hasText:'固定 Mock（本地模拟）' })
  const update = response('PUT','/api/v1/admin/ai/provider')
  await card.getByRole('button',{name:'切换到此模式'}).click()
  assert.equal((await (await update).json()).mode,'MOCK')
  await page.getByText('MOCK',{exact:true}).first().waitFor()
  const free = page.locator('.mode-card').filter({ hasText:'免费优先' })
  const restore = response('PUT','/api/v1/admin/ai/provider')
  await free.getByRole('button',{name:'切换到此模式'}).click()
  assert.equal((await (await restore).json()).mode,'FREE_FIRST')
})

add('手机 · 职位与活动底栏、滑动高亮及后退', async () => {
  await openView('/','使用 iPhone 视口')
  await page.waitForURL(base + '/m/home')
  const tabs = page.locator('.van-tabbar')
  await page.evaluate(() => {
    window.qaTabPositions = []
    const indicator = document.querySelector('.mobile-tab-highlight')
    indicator.addEventListener('transitionrun', () => {
      const sample = () => {
        window.qaTabPositions.push(Math.round(indicator.getBoundingClientRect().x))
        if (window.qaTabPositions.length < 22) requestAnimationFrame(sample)
      }
      requestAnimationFrame(sample)
    }, {once:true})
  })
  for (const [label,route] of [['职位','jobs'],['活动','events']]) {
    await tabs.getByText(label,{exact:true}).click()
    await page.waitForURL(base + '/m/' + route)
    await tabs.locator('.van-tabbar-item--active').getByText(label,{exact:true}).waitFor()
  }
  await page.goBack()
  await tabs.locator('.van-tabbar-item--active').getByText('职位',{exact:true}).waitFor()
  assert(await page.locator('.mobile-tab-highlight').isVisible())
  assert(await page.evaluate(() => new Set(window.qaTabPositions).size >= 3), '绿色高亮未经过多个位置')
}, { mobile:true })

add('账号安全 · 管理员私信、审批与一次性重置', async () => {
  const username = 'qa_credential'
  const currentPassword = 'qa-initial-pass'
  const newPassword = 'qa-new'
  const resetPassword = 'qa-rec'
  const phone = '19900000025'
  const api = (url, data, accessToken) => page.request.post(base + '/api/v1/auth/' + url, {
    data, headers: accessToken ? { Authorization: 'Bearer ' + accessToken } : {},
  })
  const registered = await api('register', {
    username, password: currentPassword, roleKey: 'STUDENT',
    realName: '账号安全测试', major: '软件工程', education: '本科', graduationYear: 2028,
  })
  assert.equal(registered.status(), 200)
  const oldSession = (await registered.json()).data

  async function signIn(account, password) {
    await page.locator('input[autocomplete=username]').fill(account)
    await page.locator('input[autocomplete=current-password]').fill(password)
    await button('登录').click()
    await page.waitForURL(base + '/student/dashboard')
  }
  async function menuItem(label) {
    await page.locator('.actions .user').hover()
    await page.getByText(label, { exact: true }).click()
    return page.getByRole('dialog', { name: label })
  }

  await openView('/login', '登录测试账号并绑定手机号')
  await signIn(username, currentPassword)
  const binding = await menuItem('登录手机号')
  assert.equal(await binding.getByText('同时验证手机号', { exact: false }).count(), 0)
  await binding.getByLabel('手机号', { exact: true }).fill(phone)
  await binding.getByLabel('当前密码').fill('wrong-password')
  let posted = response('POST', '/api/v1/auth/phone/bind')
  await binding.getByRole('button', { name:'确认绑定' }).click()
  assert.equal((await posted).status(), 400)
  await page.getByText('当前密码错误', { exact: true }).waitFor()
  await binding.getByLabel('当前密码').fill(currentPassword)
  posted = response('POST', '/api/v1/auth/phone/bind')
  await binding.getByRole('button', { name:'确认绑定' }).click()
  const bindingState = await success(posted)
  assert.equal(bindingState.maskedPhone, '199****0025')
  assert.equal(bindingState.smsVerified, false)
  await binding.getByText(bindingState.maskedPhone).waitFor()
  await page.keyboard.press('Escape')
  await binding.waitFor({ state: 'hidden' })

  await action('修改密码并验证旧登录会话失效')
  const change = await menuItem('修改密码')
  await change.getByLabel('当前密码').fill(currentPassword)
  await change.getByLabel('新密码', { exact: true }).fill(newPassword)
  await change.getByLabel('确认新密码').fill(newPassword)
  await change.getByRole('button', { name:'保存新密码' }).click()
  await page.waitForURL(base + '/login')
  assert.equal((await api('refresh', { refreshToken: oldSession.refreshToken })).status(), 401)
  const oldAccess = await page.request.get(base + '/api/v1/auth/me', {
    headers: { Authorization: 'Bearer ' + oldSession.accessToken },
  })
  assert.equal(oldAccess.status(), 401)
  assert.equal((await api('login/password', { account: phone, password: currentPassword })).status(), 401)
  await signIn(phone, newPassword)

  await action('向管理员申请重置并核对直接重置被拒绝')
  const otherLogin = await api('login/password', { account: username, password: newPassword })
  assert.equal(otherLogin.status(), 200)
  const otherSession = (await otherLogin.json()).data
  assert.equal((await api('password/reset', { username, resetCode:'a'.repeat(32), newPassword:resetPassword })).status(), 400)
  await page.locator('.actions .user').hover()
  await page.getByText('申请重置密码', { exact:true }).click()
  const requestDialog = page.getByRole('dialog', { name:'向管理员申请重置密码' })
  await requestDialog.getByRole('button', { name:'提交重置申请' }).click()
  await requestDialog.getByText('申请已提交。', { exact:false }).waitFor()
  await requestDialog.getByRole('button', { name:'完成' }).click()

  await login(admin, 'admin')
  const adminToken = await page.evaluate(() => localStorage.getItem('accessToken'))
  await openView('/admin/users','发送私信并核实身份后授权重置')
  await page.getByPlaceholder('搜索用户名或企业名称').fill(username)
  await button('查询').click()
  const privateMessage = '账号安全自动化测试私信'
  await row(username).getByRole('button', { name:'发私信' }).click()
  const send = page.getByRole('dialog', { name:'发私信给 ' + username })
  await send.getByLabel('私信内容').fill(privateMessage)
  posted = response('POST', /^\/api\/v1\/admin\/users\/\d+\/messages$/)
  await send.getByRole('button', { name:'发送私信' }).click()
  await success(posted)
  await button('密码重置申请').click()
  const requests = page.getByRole('dialog', { name:'密码重置申请' })
  await requests.getByRole('row').filter({ hasText:username }).getByRole('button', { name:'授权重置' }).click()
  await requests.getByLabel('处理说明').fill('隔离环境账号身份已核实')
  await requests.getByLabel('当前管理员密码').fill('123456')
  await requests.getByRole('button', { name:'确认授权' }).click()
  const codeField = requests.getByLabel('一次性重置码', { exact:true })
  await codeField.waitFor()
  const resetCode = await codeField.inputValue()
  assert.match(resetCode, /^[A-Za-z0-9_-]{32}$/)
  await requests.getByRole('button', { name:'关闭凭证' }).click()
  await page.evaluate(() => localStorage.clear())
  await openView('/login', '用管理员签发的一次性重置码设置新密码')
  await button('忘记密码？').click()
  await button('我已有管理员重置码').click()
  const reset = page.getByRole('dialog', { name:'设置新密码' })
  await reset.getByLabel('用户名', { exact: true }).fill(username)
  await reset.getByLabel('管理员重置码', { exact: true }).fill(resetCode)
  await reset.getByLabel('新密码', { exact: true }).fill(resetPassword)
  await reset.getByLabel('确认新密码').fill(resetPassword)
  posted = response('POST', '/api/v1/auth/password/reset')
  await reset.getByRole('button', { name:'保存新密码' }).click()
  await success(posted)
  await reset.waitFor({ state:'hidden' })
  assert.equal((await api('refresh', { refreshToken:otherSession.refreshToken })).status(), 401)
  assert.equal((await api('password/reset', { username, resetCode, newPassword })).status(), 400)
  await signIn(phone, resetPassword)
  await openView('/student/notifications', '在通知中心查看管理员私信和重置通知')
  await page.getByText(privateMessage, { exact:true }).waitFor()
  await page.getByText('密码重置',{exact:true}).waitFor()
  assert.equal(await page.getByText(resetCode, { exact:false }).count(), 0)
  const notificationEndpoint = base + '/api/v1/notifications?pageSize=50'
  const other = await api('login/password', { account: company, password: '123456' })
  const otherToken = (await other.json()).data.accessToken
  const outsider = await page.request.get(notificationEndpoint, { headers: { Authorization: 'Bearer ' + otherToken } })
  assert.equal(outsider.status(), 200)
  assert(!(await outsider.text()).includes(privateMessage), '私信泄漏给了其他用户')
  assert.equal((await api('password/reset-from-notification', { newPassword: 'qa-another' }, otherToken)).status(), 400)

  await action('核对已登录用户从通知中设置新密码')
  assert.equal((await api('password/request-reset', { username })).status(), 200)
  const adminHeaders = { Authorization:'Bearer ' + adminToken }
  const queueUrl = base + '/api/v1/admin/password-reset-requests'
  const currentRequests = await page.request.get(queueUrl + '?status=PENDING', { headers:adminHeaders })
  const next = (await currentRequests.json()).data.list.find(entry => entry.username === username)
  assert(next)
  const decision = await page.request.post(queueUrl + '/' + next.id + '/decision', {
    headers:adminHeaders, data:{ approved:true, note:'再次核实隔离环境测试账号', currentPassword:'123456' },
  })
  assert.equal(decision.status(),200)
  await button('刷新').click()
  await page.locator('.notif-page').getByRole('button',{name:'设置新密码'}).first().click()
  const approved = page.getByRole('dialog',{name:'设置新密码'})
  await approved.getByLabel('新密码',{exact:true}).fill('qa-end')
  await approved.getByLabel('确认新密码',{exact:true}).fill('qa-end')
  await approved.getByRole('button',{name:'保存新密码'}).click()
  await page.waitForURL(base + '/login')
  await signIn(phone, 'qa-end')
})

add('手机 · 我的页面提供账号安全入口', async () => {
  await openView('/m/login', '登录手机端企业测试账号')
  await page.locator('input[autocomplete=username]').fill(company)
  await page.locator('input[autocomplete=current-password]').fill('123456')
  await button('登录').click()
  await page.waitForURL(value => value.pathname.startsWith('/m/enterprise/'))
  await page.locator('.mobile-tabbar').getByText('我的', { exact:true }).click()
  await page.waitForURL(base + '/m/profile')
  await page.getByText('登录手机号', { exact:true }).click()
  const binding = page.getByRole('dialog', { name:'登录手机号' })
  await binding.getByLabel('当前密码').waitFor()
  await binding.locator('.el-dialog__headerbtn').click()
  await binding.waitFor({ state:'hidden' })
  await page.getByText('修改密码', { exact:true }).click()
  const change = page.getByRole('dialog', { name:'修改密码' })
  await change.getByLabel('确认新密码').waitFor()
  await change.locator('.el-dialog__headerbtn').click()
  await change.waitFor({ state:'hidden' })
  await page.getByText('申请重置密码', { exact:true }).click()
  await page.getByRole('dialog', { name:'向管理员申请重置密码' }).getByRole('button', { name:'提交重置申请' }).click({ trial:true })
  await page.locator('.van-toast').waitFor({ state:'hidden' })
}, { mobile:true })

add('管理员 · 在后台按企业名称查企业和关联账号', async () => {
  await login(admin,'admin')
  await openView('/admin/companies','按企业名称查询已审核企业')
  const search = page.getByRole('textbox',{name:'搜索企业名称或账号'})
  await search.fill('星辉')
  await button('查询企业').click()
  await row('上海星辉网络有限公司').waitFor()
  await openView('/admin/users','在用户管理按企业名称找关联账号')
  await page.getByPlaceholder('搜索用户名或企业名称').fill('星辉')
  await button('查询').click()
  await row('上海星辉网络有限公司').getByText(company,{exact:true}).waitFor()
})

const careerTitle = '校园岗位探索测试工程师'
let careerJob, careerEmployer, savedOnDesktop

add('企业主页 · 维护公开资料和发布带条件的岗位', async () => {
  await login(company,'enterprise')
  await button('修改资料').click()
  const profile = page.getByRole('dialog',{name:'修改企业资料'})
  await profile.getByPlaceholder('如：互联网').fill('互联网')
  await profile.getByPlaceholder('主营业务、团队特点和成长机会').fill('本地测试团队的企业介绍')
  await profile.getByPlaceholder('办公地点、团队氛围和工作安排').fill('滨江办公区')
  await profile.getByPlaceholder('企业提供的福利与培训').fill('导师带教')
  const save = response('PUT',/^\/api\/v1\/companies\/\d+$/)
  await button('保存资料').click()
  const saved = await success(save)
  assert.equal(saved.auditStatus,'APPROVED')
  careerEmployer = saved.id
  await openView('/enterprise/jobs','发布指定城市、薪资、人数和福利的职位')
  await button('发布职位').first().click()
  await page.getByPlaceholder(/Java 后端开发工程师/).fill(careerTitle)
  await page.getByPlaceholder('如：上海',{exact:true}).fill('上海市')
  await page.getByPlaceholder('如：15k-25k').fill('8k-12k')
  await page.locator('.conditions-form .el-select').first().click()
  await page.getByRole('option',{name:'实习',exact:true}).click()
  await page.getByPlaceholder('工作园区、街道或远程办公').fill('校园路 1 号')
  await page.locator('.conditions-form .el-form-item').filter({hasText:'招聘人数'}).locator('input').fill('2')
  await page.getByPlaceholder('月数').fill('6')
  await page.getByPlaceholder('如：双休、餐补、转正机会').fill('餐补、转正机会')
  await page.getByPlaceholder(/岗位职责/).fill('维护企业软件的测试流程。')
  await page.getByPlaceholder(/任职要求/).fill('了解自动化测试和数据分析。')
  const create = response('POST','/api/v1/jobs')
  await button('发布并提交审核').click()
  const created = await success(create)
  assert.equal(created.conditions.internMonths,6)
  assert.equal(created.remainingSlots,2)
  careerJob = created.id
  await login(admin,'admin')
  const token = await page.evaluate(() => localStorage.getItem('accessToken'))
  const approved = await page.request.put(base + '/api/v1/admin/jobs/' + careerJob + '/audit', {
    headers:{Authorization:'Bearer ' + token},data:{approved:true},
  })
  assert.equal((await approved.json()).code,200)
  const publicReply = await page.request.get(base + '/api/v1/companies/' + careerEmployer + '/profile')
  const publicProfile = (await publicReply.json()).data
  assert.equal(publicProfile.introduction,'本地测试团队的企业介绍')
  assert(!('licenseUrl' in publicProfile || 'username' in publicProfile || 'rejectReason' in publicProfile))
  await openView('/companies/' + careerEmployer,'核对企业主页和该企业在招职位')
  await page.getByText('导师带教',{exact:true}).waitFor()
  await page.getByRole('link',{name:careerTitle,exact:true}).waitFor()
})

add('学生 · 保存求职意向、筛选、收藏与历史去重', async () => {
  await login(student,'student')
  await openView('/student/career?tab=preference','保存求职意向并按条件筛选')
  await page.getByPlaceholder('如：Java 开发').fill('校园岗位探索')
  await page.getByPlaceholder('如：上海',{exact:true}).fill('上海')
  await page.getByPlaceholder('如：互联网').fill('互联网')
  await page.locator('.preference .el-input-number input').fill('8000')
  const save = response('PUT','/api/v1/students/me/preference')
  await button('保存意向').click()
  await success(save)
  await openView('/student/jobs','将已保存的意向应用于公开职位')
  await button('按求职意向筛选').click()
  await page.waitForURL(url => url.searchParams.get('minSalary') === '8000')
  await page.getByRole('link',{name:careerTitle,exact:true}).click()
  await page.getByText('剩余 2 / 2 人',{exact:true}).waitFor()
  await page.getByText('餐补、转正机会',{exact:true}).waitFor()
  await button('收藏职位').click()
  await button('取消收藏').waitFor()
  await page.reload()
  await button('取消收藏').waitFor()
  await page.getByRole('link',{name:'我的收藏',exact:true}).click()
  await page.getByRole('link',{name:careerTitle,exact:true}).waitFor()
  await page.getByRole('tab',{name:'浏览历史'}).click()
  await page.waitForURL(url => url.searchParams.get('tab') === 'history')
  await page.getByRole('link',{name:careerTitle,exact:true}).waitFor()
  assert.equal(await page.getByRole('link',{name:careerTitle,exact:true}).count(),1)
  await button('清空浏览历史').click()
  await button('确认清空').click()
  await page.getByText('还没有浏览过职位',{exact:true}).waitFor()
  await page.getByRole('tab',{name:'我的收藏'}).click()
  await page.getByRole('link',{name:careerTitle,exact:true}).waitFor()
  savedOnDesktop = true
}, {needs:() => !!careerJob})

add('手机 · 同步收藏、查看企业主页与取消收藏', async () => {
  await openView('/m/login','登录同一个学生账号')
  await page.locator('input[autocomplete=username]').fill(student)
  await page.locator('input[autocomplete=current-password]').fill('123456')
  await button('登录').click()
  await page.waitForURL(url => !url.pathname.includes('login'))
  await openView('/m/career','核对桌面端保存的职位')
  await page.getByRole('link',{name:careerTitle,exact:true}).click()
  await button('取消收藏').click()
  await button('收藏职位').waitFor()
  await page.getByRole('link',{name:'企业主页',exact:true}).click()
  await page.waitForURL(base + '/m/companies/' + careerEmployer)
  await page.getByText('滨江办公区',{exact:true}).waitFor()
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
}, {mobile:true, needs:() => savedOnDesktop})

add('求职管理 · 账号隔离和失效职位处理', async () => {
  await login(student,'student')
  await openView('/student/career','确认手机端取消收藏已同步')
  await page.getByText('还没有收藏职位，打开职位详情即可收藏').waitFor()
  await openView('/student/jobs/' + careerJob,'收藏后由企业停止招聘')
  await button('收藏职位').click()
  await button('取消收藏').waitFor()
  const api = base + '/api/v1'
  const registration = await page.request.post(api + '/auth/register', {
    data:{username:'qa_other_student',password:'qa-other-pass',roleKey:'STUDENT',
      realName:'另一位测试学生',major:'软件工程',education:'本科',graduationYear:2028},
  })
  const other = (await registration.json()).data
  const headers = { Authorization:'Bearer ' + other.accessToken }
  for (const type of ['HISTORY','FAVORITES']) {
    const res = await page.request.get(api + '/students/me/job-marks?type=' + type,{headers})
    assert.equal((await res.json()).data.total,0)
  }
  const preferences = await page.request.get(api + '/students/me/preference',{headers})
  assert.equal((await preferences.json()).data.city,'')
  await login(company,'enterprise')
  const companyToken = await page.evaluate(() => localStorage.getItem('accessToken'))
  const companyHeaders = { Authorization:'Bearer ' + companyToken }
  const forbidden = await page.request.get(api + '/students/me/job-marks?type=HISTORY',{ headers:companyHeaders })
  assert.equal(forbidden.status(),403)
  const closed = await page.request.put(api + '/jobs/' + careerJob + '/close',{ headers:companyHeaders })
  assert.equal((await closed.json()).data.auditStatus,'CLOSED')
  await login(student,'student')
  await openView('/student/career','确认已停招记录可移除且不泄露职位详情')
  await page.getByText('暂不可投递',{exact:true}).waitFor()
  assert.equal(await page.getByRole('link',{name:careerTitle}).count(),0)
  await button('取消收藏').click()
  await page.getByText('还没有收藏职位，打开职位详情即可收藏').waitFor()
}, {needs:() => savedOnDesktop})

function fixturePdf() {
  const content = 'BT /F1 12 Tf 45 700 Td (QA Resume - Java and MySQL) Tj ET'
  const objects = [
    '<< /Type /Catalog /Pages 2 0 R >>', '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>',
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>', '<< /Length ' + content.length + ' >>\nstream\n' + content + '\nendstream',
  ]
  let file = '%PDF-1.4\n'
  const offsets = objects.map((value,index) => {
    const offset = file.length
    file += (index+1) + ' 0 obj\n' + value + '\nendobj\n'
    return String(offset).padStart(10,'0') + ' 00000 n \n'
  })
  const end = file.length
  return Buffer.from(file + 'xref\n0 6\n0000000000 65535 f \n' + offsets.join('') +
    'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n' + end + '\n%%EOF\n')
}

function report() {
  const escape = text => String(text ?? '').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;')
  const labels = {PASS:'通过',FAIL:'失败',BLOCKED:'阻塞'}
  const counts = Object.entries(labels).map(([key,label]) => results.filter(result => result.status===key).length + ' 项' + label).join(' · ')
  const items = results.map(({ title,status,detail,shot,ms }) => '<tr><td>' + escape(title) +
    '</td><td class="' + status + '">' + labels[status] + '</td><td>' + (ms/1000).toFixed(1) +
    ' 秒</td><td>' + escape(detail) + (shot ? ' <a href="' + shot + '">截图</a>' : '') + '</td></tr>').join('')
  fs.writeFileSync(path.join(output,'report.html'), '<!DOCTYPE html><html lang="zh-CN"><meta charset="utf-8">' +
    '<meta name="viewport" content="width=device-width,initial-scale=1"><title>校园直聘 · 浏览器测试报告</title>' +
    '<style>body{font:15px/1.6 system-ui,sans-serif;background:#f0f5f7;color:#142d43;margin:32px}main{max-width:1060px;margin:auto}' +
    'table{width:100%;border-collapse:collapse;background:white}td,th{padding:12px;text-align:left;border-bottom:1px solid #d9e2e8}td:last-child{white-space:pre-wrap;overflow-wrap:anywhere}' +
    '.PASS{color:#17633e}.FAIL{color:#a52633}.BLOCKED{color:#775923}a{color:#20547a}</style><main><h1>校园直聘浏览器测试</h1><p>' +
    escape(counts) + '</p><table><thead><tr><th>场景</th><th>结果</th><th>用时</th><th>证据</th></tr></thead><tbody>' + items +
    '</tbody></table><p>本次使用本地独立 MySQL、合成账号和 Mock AI 网关。功能入口、主要操作和状态变化的覆盖详见上表。真实短信、线上模型与所有边界分支需单独验证。</p></main>')
  fs.writeFileSync(path.join(output,'results.json'),JSON.stringify(results,null,2))
}

// This scenario needs the original unmodified student, job and application fixtures.
if (process.argv.includes('--delivery')) {
  cases.length = 0
  add('正式录用、岗位推荐与就业审核', async () => {
    await login(student,'student')
    const token = await page.evaluate(() => localStorage.getItem('accessToken'))
    async function api(method,path,data,auth=token) {
      const res=await page.request.fetch(base+'/api/v1'+path,{method,data,headers:{Authorization:'Bearer '+auth}})
      const body=await res.json()
      assert.equal(body.code,200,path+' '+body.message)
      return body.data
    }
    const sign=async account=>(await api('POST','/auth/login/password',{account,password:'123456'})).accessToken
    const hr=await sign(company), manager=await sign(admin)
    await openView('/student/agent?q=帮我找Java岗位','按默认简历匹配在招岗位')
    await button('查看并投递').first().waitFor({timeout:8000})
    const answer=await api('POST','/students/me/agent',{question:'帮我找上海月薪8000以上的 Java 实习岗位'})
    assert.equal(answer.filters.city,'上海')
    assert.equal(answer.filters.minSalary,8000)
    assert.equal(answer.filters.jobType,'实习')
    assert.equal(answer.filters.keyword,'Java')
    for (const skill of ['Rust','Elixir']) {
      const specific=await api('POST','/students/me/agent',{question:'帮我找上海 '+skill+' 实习岗位'})
      assert.equal(specific.filters.keyword,skill)
      assert.equal(specific.filters.city,'上海')
      assert.equal(specific.filters.jobType,'实习')
    }
    await action('完成三轮面试并发出通知书')
    const app=await api('POST','/applications',{jobId:4})
    await api('PUT','/applications/'+app.id+'/view',{},hr)
    const date=n=>future(n).replace('T',' ')+':00'
    let round=await api('POST','/interviews/'+app.id+'/invite',{interviewTime:date(2)},hr)
    for(let n=1;n<=3;n++){
      await api('PUT','/interviews/'+round.id+'/confirm',{})
      await api('PUT','/interviews/'+round.id+'/feedback',{result:'PASS',...n<3?{nextInterviewTime:date(2+n)}:{offer:{
        pay:'9000 元/月',startsOn:future(0).slice(0,10),workplace:'福州',probation:'无',instructions:'报到请携带证件'
      }}},hr)
      if(n<3)round=(await api('GET','/interviews/records/'+app.id)).find(r=>r.round===n+1)
    }
    const path='/offers/'+app.id
    await api('POST',path+'/extension',{reason:'安排到岗时间'})
    await api('PUT',path+'/extension?approve=true',{},hr)
    await openView('/student/offers?id='+app.id,'查看通知书并接受录用')
    await page.getByRole('dialog').getByText('录用通知书',{exact:true}).waitFor()
    await api('PUT','/applications/'+app.id+'/offer/confirm',{accept:true})
    await api('PUT',path+'/join',{},hr)
    assert((await api('GET','/offers')).some(x=>x.id===app.id && x.joinedAt && x.extension==='APPROVED'))
    const create=(username,major)=>api('POST','/admin/teachers',{username,password:'123456',major,name:'测试老师'},manager)
    await create('teacher_qa','计算机科学与技术')
    await create('teacher_other','软件工程')
    const teacher=await sign('teacher_qa'),other=await sign('teacher_other')
    const upload=async()=>{
      const res=await page.request.post(base+'/api/v1/students/me/proofs/'+app.id,{headers:{Authorization:'Bearer '+token},multipart:{file:{name:'proof.pdf',mimeType:'application/pdf',buffer:fixturePdf()}}})
      const body=await res.json()
      assert.equal(body.code,200,body.message)
    }
    await action('提交证明、校验专业隔离、退回重交并通过')
    await upload()
    const roster=async t=>(await api('GET','/teacher/roster',undefined,t)).rows.find(s=>s.id===app.id)
    assert(!(await roster(other)))
    assert.equal((await roster(teacher)).proof,'PENDING')
    const download=async t=>page.request.get(base+'/api/v1/proofs/'+app.id+'/download',{headers:{Authorization:'Bearer '+t}})
    assert((await download(teacher)).headers()['content-type'].includes('pdf'))
    assert(!(await download(other)).headers()['content-type'].includes('pdf'))
    const review='/teacher/proofs/'+app.id
    await api('PUT',review,{revision:1,approve:false,reason:'补交完整文件'},teacher)
    await upload()
    await api('PUT',review,{revision:2,approve:true},teacher)
    assert.equal((await roster(teacher)).proof,'APPROVED')
    await login('teacher_qa','teacher')
    await page.getByText('已通过',{exact:true}).first().waitFor()
    const [csv]=await Promise.all([page.waitForEvent('download'),button('导出当前名单（CSV）').click()])
    assert(csv.suggestedFilename().endsWith('.csv'))
  })
}

async function run() {
  await new Promise((resolve,reject) => server.once('error',reject).listen(Number(port),'127.0.0.1',resolve))
  browser = await chromium.launch({ executablePath:chrome, headless:!headed, slowMo:Number(speed),
    args:['--disable-background-networking','--window-size=1380,970'] })
  for (const entry of cases) {
    current = entry
    const start = Date.now()
    const result = {title:entry.title}
    console.log('\n[' + (results.length+1) + '/' + cases.length + '] ' + entry.title)
    if (entry.needs && !entry.needs()) {
      result.status='BLOCKED'
      result.detail='前序用例未创建所需测试数据'
    } else {
      const context = await browser.newContext(entry.mobile ? devices['iPhone 13'] : {viewport:{width:1320,height:850}})
      await context.route('**/*', route => route.request().url().startsWith(base + '/') ? route.continue() : route.abort())
      const banner = '[' + (results.length+1) + '/' + cases.length + '] ' + entry.title
      await context.addInitScript(renderBanner,banner)
      page = await context.newPage()
      page.setDefaultTimeout(11000)
      try {
        result.detail=await entry.run()
        result.status='PASS'
      } catch (error) {
        result.status='FAIL'
        result.detail=error.message.split('\n').slice(0,10).join('\n')
      } finally {
        if (page.url().startsWith(base + '/')) {
          result.shot='evidence/' + String(results.length+1).padStart(2,'0') + '.png'
          await page.screenshot({path:path.join(output,result.shot),timeout:4000}).catch(() => { delete result.shot })
        }
        if (headed) await sleep(830)
        await context.close()
      }
    }
    result.ms=Date.now()-start
    results.push(result)
    console.log(result.status + ' ' + entry.title + (result.detail ? ' · ' + result.detail : ''))
    report()
  }
  process.exitCode = results.some(result => result.status!=='PASS') ? 1 : 0
}

run().catch(error => { console.error(error.message); process.exitCode=2 }).finally(async () => {
  await browser?.close()
  for (const socket of upgraded) socket.destroy()
  server.closeAllConnections()
  server.close()
})
