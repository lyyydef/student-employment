<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { authApi } from '@/api/auth'
import type { LoginMethod } from '@/utils/phone'

const method = defineModel<LoginMethod>({ required: true })
const smsAvailable = ref<boolean | null>(null)
const request = new AbortController()
const options: { value: LoginMethod; label: string }[] = [
  { value: 'password', label: '密码登录' },
  { value: 'sms', label: '短信验证码' },
]

onMounted(async () => {
  try {
    const options = await authApi.loginOptions(request.signal)
    if (request.signal.aborted) return
    smsAvailable.value = options.smsAvailable
    if (!options.smsAvailable) method.value = 'password'
  } catch {
    if (!request.signal.aborted) method.value = 'password'
  }
})

onBeforeUnmount(() => request.abort())
</script>

<template>
  <div v-if="smsAvailable" class="login-methods" role="group" aria-label="登录方式">
    <button
      v-for="option in options"
      :key="option.value"
      type="button"
      :aria-pressed="method === option.value"
      @click="method = option.value"
    >{{ option.label }}</button>
  </div>
  <p v-else-if="smsAvailable === false" class="login-method-note">短信登录暂未开放，请使用密码登录。</p>
</template>

<style scoped>
.login-method-note {
  margin: 8px 0 18px;
  color: var(--career-muted);
  font-size: 13px;
}
.login-methods {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px;
  padding: 4px;
  margin: 8px 0 18px;
  border: 1px solid var(--career-line);
  border-radius: 12px;
  background: var(--career-paper);
}
.login-methods button {
  min-height: 36px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--career-muted);
  font: inherit;
  font-size: 13px;
  font-weight: 650;
  cursor: pointer;
}
.login-methods button:hover { color: var(--career-ink); }
.login-methods button[aria-pressed="true"] {
  background: var(--career-night);
  color: white;
}
</style>
