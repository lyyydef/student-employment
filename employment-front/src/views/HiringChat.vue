<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { chatApi, type ChatMessage, type Conversation, type Draft } from '@/api/hiring'
import { jobsApi } from '@/api/job'
import { resumesApi, type ResumeVersion } from '@/api/resume'
import { useUserStore } from '@/stores/user'
import { onWsNotification } from '@/composables/useWebSocket'
import { formatDate } from '@/utils/format'
import SharedResume from '@/components/SharedResume.vue'

const route = useRoute()
const router = useRouter()
const student = useUserStore().roleKey === 'STUDENT'
const threads = ref<Conversation[]>([])
const selected = ref<number>()
const active = computed(() => threads.value.find(t => t.id === selected.value))
const messages = ref<ChatMessage[]>([])
const more = ref(false)
const content = ref('')
const sending = ref(false)
const opening = ref(false)
const loadingOlder = ref(false)
const offline = ref(false)
const pane = ref<HTMLElement>()
const preview = ref<ResumeVersion | null>(null)
const picker = ref(false)
const options = ref<{id: number; title: string}[]>([])
const chosen = ref<number>()
const preparing = ref(false)
const replies = student
  ? ['您好，我想了解一下这个岗位的招聘安排。','请问方便安排面试吗？','收到，谢谢您的回复！']
  : ['你好，请发送一份简历，方便进一步了解。','请问最快什么时候可以到岗？','已收到，感谢关注。']
let refreshId = 0
let openingId = 0
let timer: ReturnType<typeof setInterval> | undefined
let unsubscribe: (() => void) | undefined
let retry: { thread: number; draft: Draft } | undefined

async function refresh(scroll = false) {
  const current = ++refreshId
  const id = selected.value
  try {
    const [list, rows] = await Promise.all([chatApi.threads(id), id ? chatApi.messages(id) : Promise.resolve([])])
    if (current !== refreshId) return
    offline.value = false
    threads.value = list
    if (!id) return
    const nearBottom = !pane.value || pane.value.scrollHeight - pane.value.scrollTop - pane.value.clientHeight < 75
    const earliest = rows.at(-1)?.id
    const overlap = earliest && messages.value.some(m => m.id === earliest)
    const prior = overlap ? messages.value.filter(m => m.id < earliest) : []
    if (!prior.length) more.value = rows.length === 50
    messages.value = [...prior, ...rows.reverse()]
    if (scroll || nearBottom) {
      await nextTick()
      if (current === refreshId && pane.value) pane.value.scrollTop = pane.value.scrollHeight
    }
    const latest = rows.at(-1)
    if (latest && current === refreshId && active.value && rows.some(m => !m.mine && !m.read) && !document.hidden) {
      await chatApi.read(id,latest.id)
      if (current === refreshId && active.value) active.value.unread = 0
    }
  } catch {
    if (current === refreshId) offline.value = true
  }
}

async function older() {
  const first = messages.value[0]
  const id = selected.value
  if (!id || !first || loadingOlder.value) return
  loadingOlder.value = true
  try {
    const rows = await chatApi.messages(id, first.id)
    if (selected.value !== id || messages.value[0]?.id !== first.id) return
    const height = pane.value?.scrollHeight ?? 0
    more.value = rows.length === 50
    messages.value.unshift(...rows.reverse())
    await nextTick()
    if (pane.value) pane.value.scrollTop += pane.value.scrollHeight - height
  } catch {
    offline.value = true
  } finally { loadingOlder.value = false }
}

function select(id?: number) {
  if (sending.value) return
  void router.replace({ path: route.path, query: id ? { thread: id } : {} })
}

async function openQuery() {
  const request = ++openingId
  refreshId++
  opening.value = true
  picker.value = false
  preview.value = null
  selected.value = undefined
  messages.value = []
  more.value = false
  content.value = ''
  try {
    const { applicationId, jobId, thread, invite } = route.query
    if (applicationId || jobId) {
      const id = await chatApi.start(applicationId ? { applicationId:Number(applicationId) } : { jobId:Number(jobId) })
      if (request === openingId) await router.replace({ path: route.path, query:{thread:id, invite} })
      return
    }
    selected.value = Number(thread) || undefined
    await refresh(true)
    if (request === openingId && active.value && !student && invite === '1') await chooseCard()
  } catch {
    if (request === openingId) offline.value = true
  } finally { if (request === openingId) opening.value = false }
}

async function send(payload: Omit<Draft, 'clientId'>) {
  const id = selected.value
  if (!id || sending.value || (payload.content !== undefined && !payload.content.trim())) return
  const old = retry?.draft
  const same = retry?.thread === id && old && old.content === payload.content &&
    old.resumeId === payload.resumeId && old.sharedJobId === payload.sharedJobId
  const draft = same ? old : { ...payload, clientId: Array.from(crypto.getRandomValues(new Uint32Array(4))).join('_') }
  retry = {thread:id, draft}
  sending.value = true
  try {
    await chatApi.send(id, draft)
    retry = undefined
    if (selected.value !== id) return
    if (payload.content) content.value = ''
    picker.value = false
    await refresh(true)
  } catch {
    // 保留未成功发送的内容和请求标识。
  } finally { sending.value = false }
}

async function chooseCard() {
  if (preparing.value) return
  preparing.value = true
  const id = selected.value
  try {
    if (student) {
      const list = await resumesApi.list()
      options.value = list.filter(r => r.id).map(r => ({ id:r.id!, title:r.title || '个人简历' }))
    } else {
      const list = []
      for (let page = 1; ; page++) {
        const result = await jobsApi.myJobs({ auditStatus:'APPROVED', pageNum:page, pageSize:100, sortField:'id', sortOrder:'desc' })
        list.push(...result.list.filter(job => job.recruiting))
        if (!result.list.length || page * result.pageSize >= result.total) break
      }
      options.value = list.map(job => ({id:job.id, title:job.title}))
    }
    if (selected.value !== id) return
    if (!options.value.length) {
      ElMessage.info(student ? '请先创建简历' : '暂无可邀请的在招职位')
      return
    }
    chosen.value = options.value[0].id
    picker.value = true
  } catch {
    // 请求层显示错误。
  } finally { preparing.value = false }
}

async function share() {
  const id = chosen.value
  if (!id || !active.value) return
  const thread = selected.value
  if (student) {
    try {
      await ElMessageBox.confirm(`确认向${active.value.contact}发送所选简历的当前内容、联系方式和全部附件？对方可在会话中查看此版本。`, '确认分享简历')
    } catch { return }
  }
  if (selected.value === thread) await send(student ? {resumeId:id} : {sharedJobId:id})
}

async function viewResume(message: ChatMessage) {
  const id = selected.value
  try {
    const version = await chatApi.resume(message.id)
    if (selected.value === id) preview.value = version
  } catch { /* 请求层提示 */ }
}

function sync() {
  if (!document.hidden && !opening.value && !loadingOlder.value && !sending.value && !offline.value) void refresh()
}
watch(() => route.fullPath, openQuery, { immediate:true })
onMounted(() => {
  unsubscribe = onWsNotification(sync)
  timer = setInterval(sync, 15000)
  document.addEventListener('visibilitychange', sync)
})
onBeforeUnmount(() => {
  refreshId++
  openingId++
  unsubscribe?.()
  clearInterval(timer)
  document.removeEventListener('visibilitychange', sync)
})
</script>

<template>
  <section class="chat-layout" :class="{ talking: active }" v-loading="opening">
    <aside class="threads">
      <header><h2>招聘沟通</h2><el-button link @click="refresh()">刷新</el-button></header>
      <button v-for="t in threads" :key="t.id" class="thread" :class="{ current: t.id === selected }"
              :disabled="sending" @click="select(t.id)">
        <strong>{{ t.contact }}<small v-if="t.unread">{{ t.unread }}</small></strong>
        <span>{{ t.title }}</span><span>{{ t.lastMessage || '开始沟通' }}</span>
      </button>
      <el-empty v-if="!opening && !threads.length" :description="student ? '在职位详情中联系企业' : '在候选人管理中联系学生'" />
    </aside>
    <div v-if="active" class="conversation">
      <header>
        <el-button class="back" link @click="select()">返回</el-button>
        <div><strong>{{ active.contact }}</strong><p>{{ active.title }}</p></div>
        <el-button v-if="offline" link type="danger" @click="refresh()">重新连接</el-button>
      </header>
      <div ref="pane" class="messages" role="log" aria-label="聊天记录">
        <el-button v-if="more" link :loading="loadingOlder" @click="older">加载更早消息</el-button>
        <el-empty v-if="!messages.length" description="发送第一条消息" :image-size="64" />
        <div v-for="msg in messages" :key="msg.id" class="message" :class="{ mine: msg.mine }">
          <router-link v-if="msg.sharedJobId" class="bubble card" :to="'/jobs/' + msg.sharedJobId">{{ msg.content }} ↗</router-link>
          <button v-else-if="msg.resume" class="bubble card" @click="viewResume(msg)">{{ msg.content }} ↗</button>
          <p v-else class="bubble">{{ msg.content }}</p>
          <small>{{ formatDate(msg.sentAt,true) }} {{ msg.mine ? msg.read ? '已读' : '未读' : '' }}</small>
        </div>
      </div>
      <footer>
        <div class="tools">
          <el-dropdown trigger="click" @command="content = String($event)">
            <el-button size="small" :disabled="sending">快捷回复</el-button>
            <template #dropdown><el-dropdown-menu>
              <el-dropdown-item v-for="item in replies" :key="item" :command="item">{{ item }}</el-dropdown-item>
            </el-dropdown-menu></template>
          </el-dropdown>
          <el-button size="small" :loading="preparing" :disabled="sending" @click="chooseCard">{{ student ? '发送简历' : '邀请投递' }}</el-button>
        </div>
        <form @submit.prevent="send({ content:content.trim() })">
          <el-input v-model="content" type="textarea" :rows="2" maxlength="1500" resize="none" :disabled="sending"
                    placeholder="输入消息" aria-label="消息内容" @keydown.ctrl.enter.prevent="content.trim() && send({ content:content.trim() })" />
          <el-button type="primary" :disabled="!content.trim()" :loading="sending" native-type="submit">发送</el-button>
        </form>
      </footer>
    </div>
    <el-empty v-else class="choose" :description="offline ? '加载失败，请刷新会话' : '选择一个会话开始沟通'" />
    <el-dialog v-model="picker" :title="student ? '发送简历' : '邀请投递'" width="min(460px, 94%)" append-to-body>
      <el-select v-model="chosen" filterable :aria-label="student ? '选择简历' : '选择职位'">
        <el-option v-for="opt in options" :key="opt.id" :label="opt.title" :value="opt.id" />
      </el-select>
      <template #footer><el-button type="primary" :loading="sending" @click="share">{{ student ? '分享简历' : '发送职位邀请' }}</el-button></template>
    </el-dialog>
    <el-dialog :model-value="!!preview" title="简历快照" append-to-body width="min(620px,94%)" @close="preview = null">
      <SharedResume v-if="preview" :version="preview" />
    </el-dialog>
  </section>
</template>

<style scoped lang="scss">
.chat-layout { @include card; display: grid; grid-template-columns: 280px minmax(0,1fr); height: calc(100dvh - 140px); min-height: 390px; overflow: hidden; }
.threads { overflow-y: auto; border-right: 1px solid $border; }
header, form, .tools { display: flex; align-items: center; gap: 10px; }
header { padding: 15px 18px; justify-content: space-between; border-bottom: 1px solid $border; overflow-wrap: anywhere; }
header p { color: $text-muted; font-size: 13px; margin-top: 4px; }
h2 { font-size: 18px; }
.thread { width: 100%; display: grid; gap: 5px; padding: 16px; font: inherit; text-align: left; border: 0; border-bottom: 1px solid $border-light; background: white; cursor: pointer; color: $ink; }
.thread:hover, .current { background: $surface; }
.thread span, .thread strong { @include ellipsis; }
.thread span { font-size: 13px; color: $text-secondary; }
.thread small { float: right; padding: 1px 6px; border-radius: 12px; background: $status-red; color: white; }
.conversation { display: grid; grid-template-rows: auto minmax(0,1fr) auto; min-height: 0; }
.messages { padding: 16px; overflow-y: auto; background: $bg-page; }
.message { display: flex; flex-direction: column; align-items: flex-start; margin-bottom: 16px; gap: 5px; }
.message small { color: $text-muted; }
.bubble { background: white; border: 1px solid $border; padding: 10px 14px; border-radius: 4px 14px 14px; color: $ink;
  max-width: 82%; white-space: pre-wrap; overflow-wrap: anywhere; font: inherit; text-align: left; line-height: 1.65; }
.mine { align-items: flex-end; .bubble { background: $highlight-surface; border-radius: 14px 4px 14px 14px; } }
.card { cursor: pointer; font-weight: 650; }
footer { padding: 13px 18px; border-top: 1px solid $border; }
.tools { margin-bottom: 10px; }
.back { display: none; }
@media (max-width: 860px) {
  .chat-layout { grid-template-columns: minmax(0,1fr); height: calc(100dvh - 238px); min-height: 320px; }
  .talking .threads, .choose { display: none; }
  .back { display: inline-flex; }
  footer { padding: 10px; }
}
</style>
