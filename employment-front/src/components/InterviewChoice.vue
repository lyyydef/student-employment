<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { ref } from 'vue'
import type { InterviewVO } from '@/api/interview'
import { formatDateTime } from '@/utils/format'

const props = defineProps<{ interview: InterviewVO }>()
const emit = defineEmits<{ choose: [time: string] }>()
const visible = ref(false)
const choice = ref('')
function expired(time: string) {
  return Date.parse(time.replace(' ', 'T') + '+08:00') <= Date.now()
}
function open() {
  choice.value = ''
  visible.value = true
}
function confirm() {
  if (!choice.value || expired(choice.value)) return
  visible.value = false
  emit('choose',choice.value)
}
</script>
<template>
  <el-button size="small" type="primary" @click="open">选择时间（{{ props.interview.availableTimes?.length }}）</el-button>
  <el-dialog v-model="visible" append-to-body :z-index="3500" title="预约面试时间" width="min(430px, 94%)">
    <p>{{ interview.roundName }} · {{ interview.location || '地点待定' }}（北京时间）</p>
    <el-radio-group v-model="choice" class="options">
      <el-radio v-for="time in interview.availableTimes" :key="time" :value="time" :disabled="expired(time)" border>
        {{ formatDateTime(time) }} {{ expired(time) ? '已过期' : '' }}
      </el-radio>
    </el-radio-group>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :disabled="!choice || expired(choice)" @click="confirm">确认预约</el-button>
    </template>
  </el-dialog>
</template>
<style scoped>
.options { display: grid; margin-top: 15px; gap: 9px; }
.options .el-radio { margin: 0; }
</style>
