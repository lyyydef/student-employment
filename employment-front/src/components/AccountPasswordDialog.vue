<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, ref, useId, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api/auth'

const props = defineProps<{ account?: string }>()
const emit = defineEmits<{ updated: [] }>()
const mode = defineModel<'change' | 'request' | 'approved' | null>({ required: true })
const id = useId()
const currentPassword = ref('')
const newPassword = ref('')
const confirmation = ref('')
const username = ref('')
const resetCode = ref('')
const hasResetCode = ref(false)
const saving = ref(false)
const submitted = ref(false)

const open = computed({
  get: () => mode.value !== null,
  set: (value) => { if (!value) mode.value = null },
})
const requesting = computed(() => mode.value === 'request' && !hasResetCode.value)
const title = computed(() => mode.value === 'change' ? '修改密码'
  : requesting.value ? '向管理员申请重置密码' : '设置新密码')

watch(mode, () => {
  currentPassword.value = ''
  newPassword.value = ''
  confirmation.value = ''
  username.value = props.account ?? ''
  resetCode.value = ''
  hasResetCode.value = false
  submitted.value = false
})

async function submit() {
  if (saving.value || !mode.value) return
  if (!requesting.value && newPassword.value !== confirmation.value) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  saving.value = true
  try {
    if (requesting.value) {
      await authApi.requestPasswordReset(username.value)
      submitted.value = true
      return
    }
    if (mode.value === 'change') await authApi.changePassword(currentPassword.value, newPassword.value)
    else if (mode.value === 'approved') await authApi.resetFromNotification(newPassword.value)
    else await authApi.resetPassword(username.value, resetCode.value, newPassword.value)

    ElMessage.success('密码已更新，请使用新密码登录')
    mode.value = null
    emit('updated')
  } catch {
    // 请求层会呈现后端提示。
  } finally {
    currentPassword.value = ''
    saving.value = false
  }
}

function toggleResetCode() {
  hasResetCode.value = !hasResetCode.value
  submitted.value = false
  resetCode.value = ''
}
</script>

<template>
  <el-dialog v-model="open" :title="title" width="min(440px, calc(100% - 28px))" append-to-body destroy-on-close
             :show-close="!saving" :close-on-click-modal="!saving" :close-on-press-escape="!saving">
    <div v-if="submitted" class="phone-auth">
      <p class="phone-hint" role="status">申请已提交。管理员核实身份后会在通知中心发出重置通知，或通过已核实的联系方式提供重置码。</p>
      <el-button type="primary" @click="open = false">完成</el-button>
      <el-button v-if="!account" link type="primary" @click="toggleResetCode">我已有管理员重置码</el-button>
    </div>
    <form v-else class="phone-auth" @submit.prevent="submit">
      <p v-if="requesting" class="phone-hint">提交用户名后，等待管理员核实身份并处理申请。</p>
      <p v-else-if="mode === 'request'" class="phone-hint">使用管理员提供的一次性重置码。重置成功后需要重新登录。</p>
      <p v-else class="phone-hint">保存成功后，旧登录凭证会失效。</p>

      <div v-if="mode === 'change'" class="phone-field">
        <label :for="id + '-current'">当前密码</label>
        <input :id="id + '-current'" v-model="currentPassword" type="password" autocomplete="current-password"
               maxlength="72" required />
      </div>
      <div v-if="mode === 'request' && !account" class="phone-field">
        <label :for="id + '-username'">用户名</label>
        <input :id="id + '-username'" v-model.trim="username" autocomplete="username" maxlength="50" required />
      </div>
      <div v-if="mode === 'request' && hasResetCode" class="phone-field">
        <label :for="id + '-code'">管理员重置码</label>
        <input :id="id + '-code'" v-model.trim="resetCode" type="password" autocomplete="off"
               maxlength="32" pattern="[A-Za-z0-9_\-]{32}" required />
      </div>
      <template v-if="!requesting">
        <div class="phone-field">
          <label :for="id + '-new'">新密码</label>
          <input :id="id + '-new'" v-model="newPassword" type="password" autocomplete="new-password"
                 placeholder="6～32 位" minlength="6" maxlength="32" required />
        </div>
        <div class="phone-field">
          <label :for="id + '-confirm'">确认新密码</label>
          <input :id="id + '-confirm'" v-model="confirmation" type="password" autocomplete="new-password"
                 maxlength="32" required />
        </div>
      </template>
      <el-button type="primary" native-type="submit" :loading="saving">
        {{ requesting ? '提交重置申请' : '保存新密码' }}
      </el-button>
      <el-button v-if="mode === 'request' && !account" link type="primary" :disabled="saving" @click="toggleResetCode">
        {{ hasResetCode ? '向管理员申请' : '我已有管理员重置码' }}
      </el-button>
    </form>
  </el-dialog>
</template>

<style scoped src="@/assets/styles/phone-auth.css"></style>
