<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Bell, CircleCheck, CopyDocument, Iphone, Lock, TopRight } from '@element-plus/icons-vue'
import qrcode from 'qrcode-generator'
import CampusBrand from '@/components/CampusBrand.vue'

interface Invitation {
  phone: string
  pairKey: string
  expiresAt: string
  publicOrigin: string
  username: string
  password: string
}

interface SmsMessage {
  code: string
  sentAt: string
  expiresAt: string
}

interface Mailbox {
  phone: string
  expiresAt: string
  messages: SmsMessage[]
}

const route = useRoute()
const router = useRouter()
const readerStorage = 'campus-demo-sms-reader'
const pairingKey = computed(() => new URLSearchParams(route.hash.slice(1)).get('pair') ?? '')
const readerKey = ref(sessionStorage.getItem(readerStorage) ?? '')
const operatorKey = ref('')
const invite = ref<Invitation>()
const paired = ref(false)
const mailbox = ref<Mailbox>()
const receiverMode = ref(Boolean(pairingKey.value || readerKey.value))
const working = ref(false)
const formError = ref('')
const statusText = ref('')
const copyStatus = ref('')
let active = true
let pollPending = false
let pollTimer: ReturnType<typeof setInterval>

const pairUrl = computed(() => {
  if (!invite.value) return ''
  const url = new URL('/demo-sms', invite.value.publicOrigin || window.location.origin)
  url.hash = new URLSearchParams({ pair: invite.value.pairKey }).toString()
  return url.href
})

const qrImage = computed(() => {
  if (!pairUrl.value) return ''
  const code = qrcode(0, 'M')
  code.addData(pairUrl.value, 'Byte')
  code.make()
  return code.createDataURL(5, 20)
})

class DemoRequestError extends Error {
  constructor(message: string, public readonly status: number) {
    super(message)
  }
}

async function request<T>(path: string, options: { key?: string; method?: string; body?: object } = {}): Promise<T> {
  const headers = new Headers()
  if (options.key) headers.set('X-Demo-Inbox-Key', options.key)
  if (options.body) headers.set('Content-Type', 'application/json')
  const response = await fetch('/api/v1/demo-sms' + path, {
    method: options.method ?? 'GET',
    headers,
    body: options.body ? JSON.stringify(options.body) : undefined,
    cache: 'no-store',
  })
  const result = await response.json().catch(() => null)
  if (!response.ok || result?.code !== 200) {
    throw new DemoRequestError(result?.message || '当前站点未启用演示短信收件箱', response.status)
  }
  return result.data as T
}

async function createInbox() {
  if (working.value) return
  working.value = true
  formError.value = ''
  statusText.value = ''
  copyStatus.value = ''
  try {
    invite.value = await request<Invitation>('/session', {
      method: 'POST',
      body: { operatorKey: operatorKey.value.trim() },
    })
    operatorKey.value = ''
    paired.value = false
  } catch (error) {
    formError.value = messageOf(error)
  } finally {
    working.value = false
  }
}

async function pairInbox() {
  if (working.value || !pairingKey.value) return
  working.value = true
  formError.value = ''
  try {
    const receiver = await request<{ readerKey: string }>('/pair', { method: 'POST', key: pairingKey.value })
    readerKey.value = receiver.readerKey
    sessionStorage.setItem(readerStorage, receiver.readerKey)
    await router.replace({ hash: '' })
    await poll()
  } catch (error) {
    formError.value = messageOf(error)
  } finally {
    working.value = false
  }
}

async function poll() {
  if (!active || pollPending) return
  const key = receiverMode.value ? readerKey.value : invite.value?.pairKey
  if (!key) return
  pollPending = true
  try {
    if (receiverMode.value) {
      const next = await request<Mailbox>('/messages', { key })
      if (active && key === readerKey.value) mailbox.value = next
    } else {
      const state = await request<{ paired: boolean }>('/session', { key })
      if (active && key === invite.value?.pairKey) paired.value = state.paired
    }
    if (active) statusText.value = ''
  } catch (error) {
    if (!active) return
    if (error instanceof DemoRequestError && error.status === 404) {
      if (receiverMode.value && key === readerKey.value) {
        readerKey.value = ''
        sessionStorage.removeItem(readerStorage)
        mailbox.value = undefined
      } else if (!receiverMode.value && key === invite.value?.pairKey) {
        invite.value = undefined
      }
      statusText.value = '收件箱已结束，请在电脑端重新创建。'
    } else {
      statusText.value = '连接暂时中断，正在重试。'
    }
  } finally {
    pollPending = false
  }
}

async function copy(value: string, label: string) {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(value)
    } else {
      const field = document.createElement('textarea')
      field.value = value
      field.style.position = 'fixed'
      field.style.opacity = '0'
      document.body.append(field)
      field.select()
      const copied = document.execCommand('copy')
      field.remove()
      if (!copied) throw new Error('Copy unavailable')
    }
    copyStatus.value = label + '已复制'
  } catch {
    copyStatus.value = '请选中文字手动复制'
  }
}

function messageOf(error: unknown) {
  return error instanceof DemoRequestError ? error.message : '连接失败，请检查两个设备是否能访问演示站。'
}

function timeLabel(value: string) {
  return new Date(value).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })
}

function refreshVisibleInbox() {
  if (document.visibilityState === 'visible' && !pairingKey.value) void poll()
}

onMounted(() => {
  refreshVisibleInbox()
  document.addEventListener('visibilitychange', refreshVisibleInbox)
  pollTimer = setInterval(() => { if (!pairingKey.value) void poll() }, 1500)
})

onUnmounted(() => {
  active = false
  clearInterval(pollTimer)
  document.removeEventListener('visibilitychange', refreshVisibleInbox)
})
</script>

<template>
  <div class="sms-demo" :class="{ receiving: receiverMode }">
    <header class="demo-top">
      <CampusBrand />
      <span class="environment"><span /> 短信演示</span>
    </header>

    <main v-if="!receiverMode" class="workspace">
      <section class="workspace-intro">
        <span class="feature-icon"><Iphone aria-hidden="true" /></span>
        <h1>演示短信收件箱</h1>
        <p>在电脑上发码，用手机接收，再回填验证码登录。每次演示都会分配一个测试手机号和学生账号。</p>
        <form v-if="!invite" class="start-form" @submit.prevent="createInbox">
          <label for="demo-key">演示访问密钥</label>
          <input id="demo-key" v-model="operatorKey" type="password" autocomplete="off" maxlength="128" required />
          <button type="submit" class="primary" :disabled="working">{{ working ? '正在创建…' : '创建收件箱' }}</button>
          <p v-if="formError" class="feedback" role="alert">{{ formError }}</p>
        </form>
        <p v-else class="security-note"><Lock aria-hidden="true" /> 二维码仅能配对一次，收件箱有效期 20 分钟。</p>
        <p v-if="statusText" class="feedback" role="status">{{ statusText }}</p>
      </section>

      <section v-if="invite" class="operator-panel" aria-labelledby="pair-title">
        <div class="pairing">
          <div class="qr-frame">
            <img :src="qrImage" alt="用手机扫描配对收件箱" width="205" height="205" />
          </div>
          <div>
            <span class="status-pill" :class="{ connected: paired }"><CircleCheck v-if="paired" aria-hidden="true" />{{ paired ? '手机已配对' : '等待手机配对' }}</span>
            <h2 id="pair-title">{{ paired ? '可以发送验证码了' : '用手机扫码配对' }}</h2>
            <p>{{ paired ? '用下方的学生账号登录，打开右上角的「登录手机号」，填写测试号码，勾选「同时验证手机号，开通短信登录」后获取验证码。' : '在手机打开网页后，点「接收演示短信」。两台设备需要能访问同一个演示站。' }}</p>
            <button v-if="!paired" type="button" class="text-button" @click="copy(pairUrl, '配对链接')">复制配对链接</button>
            <small>收件箱有效至 {{ timeLabel(invite.expiresAt) }}</small>
          </div>
        </div>
        <dl class="credentials">
          <div v-for="item in [{ label: '测试手机号', value: invite.phone }, { label: '用户名', value: invite.username }, { label: '密码', value: invite.password }]" :key="item.label">
            <dt>{{ item.label }}</dt>
            <dd><code>{{ item.value }}</code><button type="button" class="copy-button" :aria-label="'复制' + item.label" @click="copy(item.value, item.label)"><CopyDocument aria-hidden="true" /></button></dd>
          </div>
        </dl>
        <div class="panel-footer">
          <a class="primary" href="/login" target="_blank" rel="noopener">打开登录页面 <TopRight aria-hidden="true" /></a>
          <button type="button" class="text-button" @click="invite = undefined; paired = false; copyStatus = ''">创建新收件箱</button>
          <span class="copy-status" role="status">{{ copyStatus }}</span>
        </div>
      </section>
    </main>

    <main v-else class="receiver">
      <span class="feature-icon"><Bell aria-hidden="true" /></span>
      <h1>演示短信收件箱</h1>
      <template v-if="pairingKey">
        <p>配对后，这台设备会接收本次演示的验证码。</p>
        <button type="button" class="primary" :disabled="working" @click="pairInbox">{{ working ? '正在配对…' : '接收演示短信' }}</button>
        <p v-if="formError" class="feedback" role="alert">{{ formError }}</p>
      </template>
      <template v-else-if="mailbox">
        <p class="receiver-number">{{ mailbox.phone }} <span>·</span> {{ timeLabel(mailbox.expiresAt) }} 结束</p>
        <div v-if="mailbox.messages.length" class="messages" aria-live="polite">
          <article v-for="message in mailbox.messages" :key="message.sentAt" class="sms-message">
            <div class="message-top"><strong>校园直聘 · 演示</strong><time :datetime="message.sentAt">{{ timeLabel(message.sentAt) }}</time></div>
            <p>账号验证验证码，有效至 {{ timeLabel(message.expiresAt) }}。</p>
            <div class="message-code">
              <strong>{{ message.code }}</strong>
              <button type="button" class="text-button" @click="copy(message.code, '验证码')">复制</button>
            </div>
          </article>
        </div>
        <div v-else class="inbox-empty"><span class="pulse" /> 已配对，等待电脑端发送验证码</div>
        <p v-if="copyStatus" class="copy-status" role="status">{{ copyStatus }}</p>
      </template>
      <p v-else-if="readerKey && !statusText" role="status">正在连接收件箱…</p>
      <p v-if="statusText" class="feedback" role="status">{{ statusText }}</p>
    </main>
  </div>
</template>

<style scoped>
.sms-demo {
  min-height: 100vh;
  background: var(--career-night);
  color: #f6f8fc;
  padding: 0 clamp(20px, 6vw, 90px) 56px;
}
.demo-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 78px;
  border-bottom: 1px solid #ffffff24;
}
.environment { display: inline-flex; align-items: center; gap: 7px; color: #d5e0f3; font-size: 13px; }
.environment span, .pulse { width: 8px; height: 8px; border-radius: 50%; background: var(--career-highlight); }
.workspace {
  max-width: 1130px;
  margin: clamp(30px, 7vw, 105px) auto 0;
  display: grid;
  grid-template-columns: minmax(230px, .9fr) minmax(390px, 1.2fr);
  align-items: start;
  gap: clamp(26px, 6vw, 103px);
}
.workspace-intro { padding-top: 22px; }
.feature-icon { display: grid; place-items: center; width: 50px; height: 50px; border-radius: 13px; background: var(--career-highlight); color: var(--career-night); }
.feature-icon svg { width: 24px; height: 24px; }
h1 { margin: 20px 0 10px; font-size: clamp(29px, 5vw, 60px); letter-spacing: -.05em; line-height: 1.12; }
.workspace-intro > p, .receiver > p { margin: 0; color: #becce4; line-height: 1.8; }
.start-form { display: grid; gap: 10px; max-width: 350px; margin-top: 28px; }
.start-form label { font-size: 14px; }
.start-form input { width: 100%; min-height: 46px; border-radius: 8px; border: 1px solid #8193b0; padding: 0 12px; background: #ffffff0c; color: white; font: inherit; }
.primary { display: inline-flex; align-items: center; justify-content: center; gap: 8px; width: fit-content; min-height: 43px; border: 0; border-radius: 9px; padding: 0 14px; color: #18233a; background: var(--career-highlight); font: inherit; font-weight: 720; cursor: pointer; }
.primary:disabled { opacity: .7; cursor: wait; }
.primary svg, .security-note svg { flex: none; width: 16px; height: 16px; }
.workspace-intro .security-note { display: flex; align-items: center; gap: 7px; margin-top: 23px; font-size: 13px; }
.feedback { color: inherit; font-size: 14px; }
.workspace-intro .feedback { margin-top: 12px; }
.operator-panel, .sms-message { border-radius: 16px; background: #f7f9fd; color: var(--career-ink); }
.operator-panel { padding: clamp(15px, 3vw, 27px); }
.pairing { display: grid; grid-template-columns: minmax(125px, 185px) 1fr; gap: clamp(10px, 2vw, 20px); align-items: center; }
.qr-frame { overflow: hidden; border-radius: 12px; border: 1px solid var(--career-line); background: white; }
.qr-frame img { display: block; width: 100%; height: auto; image-rendering: pixelated; }
.status-pill { display: inline-flex; align-items: center; gap: 5px; padding: 4px 7px; background: #eaf0f8; border-radius: 5px; font-size: 12px; }
.status-pill.connected { background: #e3f3e9; color: #215941; }
.status-pill svg { width: 14px; height: 14px; }
.pairing h2 { margin: 7px 0 4px; font-size: clamp(17px, 2.4vw, 25px); }
.pairing p, .pairing small { display: block; color: var(--career-muted); font-size: 13px; line-height: 1.7; }
.pairing small { margin-top: 5px; }
.credentials { display: grid; gap: 10px; margin: 20px 0 0; padding: 13px 0; border-block: 1px solid var(--career-line); }
.credentials > div { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.credentials dt { color: var(--career-muted); font-size: 14px; }
.credentials dd { display: flex; align-items: center; gap: 8px; margin: 0; min-width: 0; }
.credentials code { overflow-wrap: anywhere; font-size: 15px; }
.copy-button { display: grid; place-items: center; width: 34px; height: 34px; border: 1px solid var(--career-line); border-radius: 7px; background: white; color: var(--career-ink); cursor: pointer; }
.copy-button svg { width: 15px; height: 15px; }
.panel-footer { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 14px; margin-top: 17px; }
.text-button { padding: 5px 0; border: 0; background: transparent; color: inherit; cursor: pointer; font: inherit; font-size: 13px; font-weight: 690; text-decoration: underline; text-underline-offset: 4px; }
.copy-status { font-size: 13px; }
.receiver { max-width: 505px; margin: clamp(26px, 8vh, 95px) auto 0; }
.receiver h1 { font-size: clamp(31px, 8vw, 52px); }
.receiver > .primary { margin-top: 20px; }
.receiver-number { font-variant-numeric: tabular-nums; }
.receiver-number span { margin: 0 4px; }
.messages { display: grid; gap: 15px; margin-top: 19px; }
.sms-message { padding: 17px 19px; }
.message-top, .message-code { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.message-top time, .sms-message p { color: var(--career-muted); font-size: 13px; }
.sms-message p { margin: 11px 0 3px; }
.message-code > strong { font-family: ui-monospace, monospace; font-size: 33px; letter-spacing: .13em; user-select: all; }
.inbox-empty { display: flex; align-items: center; gap: 9px; padding: 20px 0; color: #d8e3f8; font-size: 14px; }
.receiver .copy-status, .receiver .feedback { margin-top: 10px; }
@media (max-width: 760px) {
  .workspace { grid-template-columns: minmax(0, 1fr); }
  .workspace-intro { padding-top: 0; }
  .demo-top { min-height: 64px; }
}
@media (max-width: 380px) {
  .pairing { grid-template-columns: minmax(0, 1fr); }
  .qr-frame { width: 165px; }
}
</style>
