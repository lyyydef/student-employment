<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { ref } from 'vue'
import { authApi } from '@/api/auth'
import SmsCodeField from '@/components/SmsCodeField.vue'
import type { LoginVO } from '@/types/api'
import { mainlandPhonePattern } from '@/utils/phone'

const emit = defineEmits<{ success: [LoginVO] }>()
const phone = ref('')
const code = ref('')
const busy = ref(false)

async function submit() {
  if (busy.value) return
  busy.value = true
  try {
    const number = phone.value.trim()
    const session = await authApi.loginBySms(number, code.value)
    emit('success', session)
  } catch {
    // 请求层已显示后端提示。
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <form class="phone-auth" @submit.prevent="submit">
    <div class="phone-field">
      <label for="phone-login">手机号</label>
      <input id="phone-login" v-model.trim="phone" type="tel" autocomplete="tel" placeholder="中国大陆手机号"
             :pattern="mainlandPhonePattern" maxlength="14" required />
    </div>

    <SmsCodeField id="phone-login-code" v-model="code" :phone="phone" :send="authApi.sendLoginCode"
                  success-text="若该手机号已绑定账号，真实发送时请查看手机短信，本地模拟时请查看后端日志。" />

    <el-button type="primary" size="large" native-type="submit" :loading="busy">登录</el-button>
    <p class="phone-hint">首次使用手机号登录，请先用原账号登录并绑定手机号。</p>
  </form>
</template>

<style scoped src="@/assets/styles/phone-auth.css"></style>
