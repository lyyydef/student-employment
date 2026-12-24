<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { INTERVIEW_CONFIRM_DAYS, interviewsApi, type InterviewVO, type RescheduleRequestVO } from '@/api/interview'
import { addDays, formatDate } from '@/utils/format'

const props = defineProps<{ interview: InterviewVO; perspective: 'student' | 'company'; canEdit: boolean }>()
const emit = defineEmits<{ close: []; changed: [] }>()
const visible = ref(true)
const loading = ref(false)
const saving = ref(false)
const failed = ref(false)
const actionError = ref('')
const history = ref<RescheduleRequestVO[]>([])
const page = ref(1)
const pageSize = ref(5)
const total = ref(0)
const proposedTime = ref('')
const reason = ref('')
const note = ref('')
const labels = { PENDING: '待审批', APPROVED: '已批准', REJECTED: '已拒绝', EXPIRED: '已过期' }
const pending = computed(() => history.value.find((item) => item.status === 'PENDING'))
const isOpen = computed(() => {
  const interview = props.interview
  if (!props.canEdit || !interview.interviewTime || !['PENDING_CONFIRM', 'CONFIRMED'].includes(interview.status)) return false
  if (!(new Date(interview.interviewTime.replace(' ', 'T')).getTime() > Date.now())) return false
  const deadline = addDays(interview.inviteTime, INTERVIEW_CONFIRM_DAYS)
  return interview.status === 'CONFIRMED' || !deadline || deadline.getTime() > Date.now()
})

async function load(nextPage = 1) {
  loading.value = true
  failed.value = false
  try {
    const result = await interviewsApi.rescheduleHistory(props.interview.id, nextPage, pageSize.value)
    page.value = nextPage
    total.value = result.total
    history.value = result.list
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (saving.value || !proposedTime.value || !reason.value.trim()) return
  saving.value = true
  actionError.value = ''
  try {
    await interviewsApi.requestReschedule(props.interview.id, proposedTime.value, reason.value.trim())
    reason.value = ''
    proposedTime.value = ''
    ElMessage.success('改期申请已提交')
  } catch (error) {
    actionError.value = error instanceof Error ? error.message : '改期申请未提交，请重试'
  } finally {
    saving.value = false
    await load()
  }
}

async function decide(approved: boolean) {
  if (saving.value || !pending.value) return
  saving.value = true
  actionError.value = ''
  try {
    await interviewsApi.decideReschedule(pending.value.id, approved, note.value.trim())
    note.value = ''
    emit('changed')
    ElMessage.success(approved ? '改期已批准' : '改期已拒绝')
  } catch (error) {
    actionError.value = error instanceof Error ? error.message : '审批未完成，请刷新后重试'
  } finally {
    saving.value = false
    await load()
  }
}

onMounted(() => load())
</script>

<template>
  <el-dialog v-model="visible" append-to-body :z-index="4000" title="面试改期" width="min(580px, 94vw)" @closed="emit('close')">
    <div v-loading="loading" class="reschedule-body">
      <p>当前安排：{{ formatDate(interview.interviewTime, true) }}</p>
      <el-alert v-if="actionError" :title="actionError" type="error" @close="actionError = ''" />
      <el-alert v-if="failed" title="改期记录加载失败" type="error" :closable="false" />
      <el-button v-if="failed" link type="primary" @click="load(page)">重试</el-button>
      <template v-else>
        <el-form
          v-if="perspective === 'student' && isOpen && page === 1 && !pending && !loading"
          label-position="top"
          @submit.prevent="submit"
        >
          <el-form-item label="希望改到">
            <el-date-picker v-model="proposedTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择新时间" :teleported="false" />
          </el-form-item>
          <el-form-item label="改期原因">
            <el-input v-model="reason" type="textarea" maxlength="200" :rows="2" show-word-limit />
          </el-form-item>
          <p>企业批准前，原安排仍然有效。</p>
          <el-button type="primary" native-type="submit" :loading="saving" :disabled="!proposedTime || !reason.trim()">提交申请</el-button>
        </el-form>
        <div v-for="item in history" :key="item.id" class="reschedule-item">
          <div><b>{{ labels[item.status] }}</b> · {{ formatDate(item.createdAt, true) }}</div>
          <p>{{ formatDate(item.originalTime, true) }} → {{ formatDate(item.proposedTime, true) }}</p>
          <p>{{ item.reason }}</p>
          <p v-if="item.decisionNote">企业回复：{{ item.decisionNote }}</p>
          <p v-if="item.decidedAt">处理时间：{{ formatDate(item.decidedAt, true) }}</p>
          <template v-if="perspective === 'company' && canEdit && item.status === 'PENDING'">
            <el-input v-model="note" maxlength="200" placeholder="回复说明（选填）" />
            <div class="decision-actions">
              <el-button :disabled="saving" @click="decide(false)">拒绝改期</el-button>
              <el-button type="primary" :disabled="saving" @click="decide(true)">批准改期</el-button>
            </div>
          </template>
        </div>
        <el-empty v-if="!history.length && !loading" description="暂无改期记录" :image-size="54" />
        <ListPagination :current-page="page" :page-size="pageSize" :page-sizes="[5, 10, 20, 50]" :total="total"
                        :disabled="saving || loading" @current-change="load" @size-change="pageSize = $event; load(1)" />
      </template>
    </div>
  </el-dialog>
</template>

<style scoped>
.reschedule-body { min-height: 100px; }
.reschedule-item { border-top: 1px solid var(--el-border-color-lighter); margin-top: 14px; padding: 12px 0 4px; overflow-wrap: anywhere; }
.reschedule-item p { margin: 6px 0; }
.decision-actions { margin-top: 10px; display: flex; justify-content: flex-end; }
</style>
