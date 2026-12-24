<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
import type { SmsDelivery } from '@/api/auth'
import { mainlandPhone } from '@/utils/phone'

const code = defineModel<string>({ required: true })
const props = defineProps<{
  id: string
  phone: string
  send: (phone: string) => Promise<SmsDelivery | null>
  successText: string
}>()

const sending = ref(false)
const seconds = ref(0)
const sentText = ref('')
const previewCode = ref('')
let timer: ReturnType<typeof setInterval> | undefined
let previewTimer: ReturnType<typeof setTimeout> | undefined
let active = true

watch(() => props.phone.trim(), () => {
  previewCode.value = ''
  sentText.value = ''
  code.value = ''
  clearTimeout(previewTimer)
})

async function sendCode() {
  const phone = props.phone.trim()
  if (sending.value || seconds.value || !mainlandPhone.test(phone)) return
  sending.value = true
  try {
    const delivery = await props.send(phone)
    if (!active) return
    if (props.phone.trim() === phone) {
      code.value = ''
      previewCode.value = delivery?.previewCode ?? ''
      sentText.value = previewCode.value ? ''
        : delivery?.channel === 'inbox' ? '请在已配对的手机演示收件箱查看验证码。'
        : delivery?.channel === 'mock' ? '本地模拟发送，请在后端日志查看验证码。'
        : props.successText
      clearTimeout(previewTimer)
      if (previewCode.value) {
        previewTimer = setTimeout(() => { previewCode.value = '' }, 5 * 60_000)
      }
    }
    const deadline = Date.now() + 60_000
    seconds.value = 60
    timer = setInterval(() => {
      seconds.value = Math.max(0, Math.ceil((deadline - Date.now()) / 1000))
      if (!seconds.value) clearInterval(timer)
    }, 250)
  } catch {
    // 请求层已显示后端提示。
  } finally {
    sending.value = false
  }
}

onUnmounted(() => {
  active = false
  clearInterval(timer)
  clearTimeout(previewTimer)
})
</script>

<template>
  <div class="phone-field">
    <label :for="id">短信验证码</label>
    <div class="code-entry">
      <input :id="id" v-model.trim="code" inputmode="numeric" autocomplete="one-time-code"
             placeholder="6 位验证码" maxlength="6" pattern="[0-9]{6}" required />
      <button type="button" :disabled="sending || seconds > 0 || !mainlandPhone.test(phone.trim())" @click="sendCode">
        {{ sending ? '发送中…' : seconds ? seconds + ' 秒后重发' : '发送验证码' }}
      </button>
    </div>
    <p v-if="sentText" class="phone-hint" role="status">{{ sentText }}</p>
    <div v-if="previewCode" class="local-preview">
      <p role="status"><span>本机测试验证码</span> <strong>{{ previewCode }}</strong></p>
      <button type="button" :disabled="code === previewCode" @click="code = previewCode">
        {{ code === previewCode ? '已填入' : '填入' }}
      </button>
    </div>
  </div>
</template>

<style scoped>
.code-entry { display: flex; gap: 8px; }
.code-entry input { min-width: 0; flex: 1; }
.code-entry button {
  flex: 0 0 auto;
  min-width: 94px;
  padding-inline: 9px;
  border: 1px solid var(--career-line);
  border-radius: 8px;
  background: var(--career-paper);
  color: var(--career-ink);
  font: inherit;
  font-size: 13px;
  font-weight: 650;
  cursor: pointer;
}
.code-entry button:disabled { color: var(--career-muted); cursor: default; opacity: .72; }
.local-preview {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid var(--career-line);
  border-radius: 8px;
  background: var(--career-paper);
  color: var(--career-ink);
}
.local-preview p { margin: 0; font-size: 13px; }
.local-preview strong {
  color: var(--career-night);
  font-family: ui-monospace, monospace;
  font-size: 18px;
  letter-spacing: .08em;
  user-select: all;
}
.local-preview button {
  min-height: 32px;
  padding: 0 10px;
  border: 0;
  border-radius: 5px;
  background: var(--career-night);
  color: #fff;
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}
.local-preview button:disabled { cursor: default; opacity: .6; }
</style>
