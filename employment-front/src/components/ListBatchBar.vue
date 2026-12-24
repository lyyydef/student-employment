<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, ref } from 'vue'
import { useListBatch } from '@/composables/useListBatch'
import RejectionReasonInput from '@/components/RejectionReasonInput.vue'

const props = defineProps<{
  batch: Pick<ReturnType<typeof useListBatch>, 'active' | 'pending' | 'selectedIds' | 'visibleOperations'
    | 'selectPage' | 'cleared' | 'toggle' | 'run'>
  disabled?: boolean
}>()

const shortcuts = computed(() => {
  const unique = new Map<string, typeof props.batch.visibleOperations.value[number]>()
  for (const item of props.batch.visibleOperations.value) unique.set(item.selectLabel, item)
  return [...unique.values()]
})

type VisibleAction = typeof props.batch.visibleOperations.value[number]
const reasonAction = ref<VisibleAction | null>(null)
const reason = ref('')

function run(item: VisibleAction) {
  if (!item.templateReason) {
    void props.batch.run(item.index)
    return
  }
  reason.value = ''
  reasonAction.value = item
}

function submitReason() {
  const action = reasonAction.value
  if (!action || !reason.value.trim()) return
  reasonAction.value = null
  void props.batch.run(action.index, reason.value)
}
</script>

<template>
  <div class="batch-bar" role="group" aria-label="当前页批量操作" :aria-busy="batch.pending.value">
    <el-button size="small" :type="batch.active.value ? 'default' : 'primary'" plain
               :disabled="disabled || batch.pending.value" @click="batch.toggle()">
      {{ batch.active.value ? '退出批量编辑' : '批量编辑' }}
    </el-button>
    <template v-if="batch.active.value">
      <span aria-live="polite">当前页已选 {{ batch.selectedIds.value.length }} 条</span>
      <el-button size="small" :disabled="disabled || batch.pending.value || !shortcuts.some((item) => item.available)"
                 @click="batch.selectPage()">全选本页</el-button>
      <el-button v-for="item in shortcuts" :key="item.selectLabel" size="small"
                 :disabled="disabled || batch.pending.value || !item.available" @click="batch.selectPage(item.index)">
        选中{{ item.selectLabel }}
      </el-button>
      <el-button size="small" link :disabled="batch.pending.value || !batch.selectedIds.value.length"
                 @click="batch.cleared()">清空选择</el-button>
      <div class="batch-actions">
        <el-button v-for="item in batch.visibleOperations.value" :key="item.index" size="small"
                   :type="item.type || 'primary'" plain
                   :disabled="disabled || batch.pending.value || !item.count" @click="run(item)">
          批量{{ item.label }}（{{ item.count }}）
        </el-button>
      </div>
    </template>
    <el-dialog :model-value="!!reasonAction" :title="'批量' + (reasonAction?.label ?? '')"
               width="min(540px, calc(100% - 24px))" append-to-body @update:model-value="!$event && (reasonAction = null)">
      <p>以下原因将发送给已选中的 {{ reasonAction?.count }} 名学生。</p>
      <RejectionReasonInput v-model="reason" />
      <template #footer>
        <el-button @click="reasonAction = null">取消</el-button>
        <el-button type="danger" :disabled="!reason.trim()" @click="submitReason">确认批量{{ reasonAction?.label }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.batch-bar,
.batch-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.batch-bar {
  margin-bottom: 12px;
  font-size: 12px;
  color: $text-secondary;
}

.batch-actions {
  margin-inline-start: auto;
}

:deep(.el-button + .el-button) {
  margin-left: 0;
}
</style>
