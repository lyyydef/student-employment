<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { http } from '@/utils/request'

const emit = defineEmits<{created:[]}>()
const show = ref(false)
const saving = ref(false)
const majors = ref<string[]>([])
const form = reactive({ name:'', username:'', password:'', major:'' })
async function open() {
  Object.assign(form,{ name:'', username:'', password:'', major:'' })
  show.value=true
  majors.value = await http.get<string[]>('/admin/teachers/majors')
}
async function save() {
  if (!form.name.trim() || !form.major || !/^[a-zA-Z_][a-zA-Z0-9_]{2,19}$/.test(form.username)
    || form.password.length<6 || !form.password.trim()) return ElMessage.warning('请填写姓名和专业，并检查用户名和密码格式')
  saving.value=true
  try {
    await http.post('/admin/teachers',form)
    show.value=false
    ElMessage.success('已创建指导老师账号，首次登录后请修改密码')
    emit('created')
  } finally { saving.value=false }
}
</script>
<template>
  <el-button @click="open">新增指导老师</el-button>
  <el-dialog v-model="show" title="新增就业指导老师" width="min(460px,94vw)" append-to-body @closed="form.password=''">
    <el-form label-position="top" @submit.prevent>
      <el-form-item label="姓名"><el-input v-model.trim="form.name" maxlength="50" /></el-form-item>
      <el-form-item label="负责专业">
        <el-select v-model="form.major" filterable placeholder="选择学生档案中的专业">
          <el-option v-for="m in majors" :key="m" :value="m" />
        </el-select>
        <small>仅可查看该专业的学生去向、审核证明并导出名单。</small>
      </el-form-item>
      <el-form-item label="用户名"><el-input v-model.trim="form.username" maxlength="20" placeholder="3–20 位字母、数字或下划线，不能以数字开头" /></el-form-item>
      <el-form-item label="初始密码"><el-input v-model="form.password" type="password" autocomplete="new-password" show-password maxlength="32" placeholder="6–32 位" /></el-form-item>
    </el-form>
    <template #footer><el-button @click="show=false">取消</el-button><el-button type="primary" :loading="saving" @click="save">创建账号</el-button></template>
  </el-dialog>
</template>
