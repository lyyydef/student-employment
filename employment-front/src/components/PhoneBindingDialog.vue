<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { ref, watch } from 'vue'
import { authApi, type PhoneBinding } from '@/api/auth'
import SmsCodeField from '@/components/SmsCodeField.vue'
import { mainlandPhonePattern } from '@/utils/phone'

const visible = defineModel<boolean>({ required: true })
const binding = ref<PhoneBinding | null>(null)
const reading = ref(false)
const saving = ref(false)
const phone = ref('')
const code = ref('')
const verifyBySms = ref(false)
const password = ref('')
let request = 0

async function loadBinding() {
  const current = ++request
  reading.value = true
  try {
    const latest = await authApi.phoneBinding()
    if (current === request) binding.value = latest
  } catch {
    // 请求层已显示后端提示。
  } finally {
    if (current === request) reading.value = false
  }
}

watch(visible, (open) => {
  if (open) {
    binding.value = null
    void loadBinding()
  } else {
    request++
    phone.value = ''
    code.value = ''
    verifyBySms.value = false
    password.value = ''
  }
})

async function submit() {
  if (saving.value) return
  const current = request
  saving.value = true
  try {
    const latest = await authApi.bindPhone(phone.value, password.value, verifyBySms.value ? code.value : undefined)
    if (request === current) binding.value = latest
  } catch {
    // 请求层已显示后端提示。
  } finally {
    password.value = ''
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="登录手机号" width="min(440px, calc(100% - 28px))" append-to-body destroy-on-close
             :show-close="!saving" :close-on-click-modal="!saving" :close-on-press-escape="!saving">
    <p v-if="reading" role="status">正在读取绑定状态…</p>
    <el-button v-else-if="!binding" @click="loadBinding">重试</el-button>
    <div v-else-if="binding.maskedPhone" role="status" class="binding-status">
      <strong>{{ binding.maskedPhone }}</strong>
      <p>{{ binding.smsAvailable && binding.smsVerified ? '已绑定，可使用手机号密码或短信验证码登录。' : '已绑定，可使用手机号和密码登录。' }}</p>
    </div>
    <form v-else class="phone-auth" @submit.prevent="submit">
      <p class="phone-hint">输入当前账号密码即可绑定。绑定后可用手机号和密码登录。</p>
      <div class="phone-field">
        <label for="binding-phone">手机号</label>
        <input id="binding-phone" v-model.trim="phone" type="tel" autocomplete="tel" placeholder="中国大陆手机号"
               :pattern="mainlandPhonePattern" maxlength="14" required />
      </div>
      <el-checkbox v-if="binding.smsAvailable" v-model="verifyBySms">同时验证手机号，开通短信登录</el-checkbox>
      <SmsCodeField v-if="verifyBySms" id="binding-code" v-model="code" :phone="phone"
                    :send="authApi.sendBindingCode" success-text="验证码请求已受理。" />
      <div class="phone-field">
        <label for="binding-password">当前密码</label>
        <input id="binding-password" v-model="password" type="password" autocomplete="current-password"
               maxlength="72" required />
      </div>
      <el-button type="primary" native-type="submit" :loading="saving">确认绑定</el-button>
    </form>
  </el-dialog>
</template>

<style scoped src="@/assets/styles/phone-auth.css"></style>
<style scoped>
.binding-status strong { font-size: 22px; color: var(--career-ink); }
.binding-status p { margin-top: 8px; }
</style>
