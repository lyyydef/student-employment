/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { computed, ref, shallowRef, watch, type Ref } from 'vue'
import { ElMessage, ElMessageBox, type TableInstance } from 'element-plus'

export interface BatchOperation<T> {
  label: string
  selectLabel: string
  eligible: (row: T) => boolean
  apply: (row: T, reason: string) => Promise<unknown>
  description?: string
  reasonLimit?: number
  templateReason?: boolean
  type?: 'danger' | 'success'
}

/** Each action uses the page's existing API and keeps the result of each request. */
export function useListBatch<T extends { id: number }>(
  rows: Readonly<Ref<T[]>>,
  operations: BatchOperation<T>[],
  refresh: () => Promise<unknown>,
) {
  const active = ref(false)
  const pending = ref(false)
  const selectedIds = ref<number[]>([])
  const table = shallowRef<TableInstance>()
  const selected = computed(() => rows.value.filter((row) => selectedIds.value.includes(row.id)))
  const selectable = (row: T) => operations.some((action) => action.eligible(row))
  const cleared = () => {
    table.value?.clearSelection()
    selectedIds.value = []
  }
  watch(rows, cleared)
  const visibleOperations = computed(() => operations.map((action, index) => ({
    index,
    label: action.label,
    selectLabel: action.selectLabel,
    type: action.type,
    templateReason: action.templateReason,
    available: rows.value.some(action.eligible),
    count: selected.value.filter(action.eligible).length,
  })))

  function updateSelection(selection: T[]) {
    selectedIds.value = selection.filter(selectable).map((row) => row.id)
  }

  function selectPage(index?: number) {
    cleared()
    const eligible = index === undefined ? selectable : operations[index].eligible
    const targets = rows.value.filter(eligible)
    if (table.value) targets.forEach((row) => table.value?.toggleRowSelection(row, true))
    else updateSelection(targets)
  }

  function toggleRow(row: T, checked: boolean) {
    if (!selectable(row)) return
    selectedIds.value = checked
      ? [...new Set([...selectedIds.value, row.id])]
      : selectedIds.value.filter((id) => id !== row.id)
  }

  function toggle() {
    cleared()
    active.value = !active.value
  }

  async function run(index: number, confirmedReason?: string) {
    if (pending.value) return
    const action = operations[index]
    const targets = selected.value.filter(action.eligible)
    if (!targets.length) return
    pending.value = true
    try {
      const title = `批量${action.label}`
      const message = `确定${action.label}当前页选中的 ${targets.length} 条记录吗？${action.description ?? ''}`
      const options = { confirmButtonText: `确认${title}`, cancelButtonText: '取消', type: 'warning' as const }
      let reason = confirmedReason?.trim() ?? ''
      if (confirmedReason !== undefined && action.reasonLimit) {
        if (reason.length < 1 || reason.length > action.reasonLimit) return
      } else if (action.reasonLimit) {
        const limit = action.reasonLimit
        const result = await ElMessageBox.prompt(message, title, {
          ...options,
          inputType: 'textarea',
          inputPlaceholder: '填写适用于所选记录的共同原因',
          inputValidator: (value: string | null) => {
            const length = value?.trim().length ?? 0
            return (length >= 1 && length <= limit) || `请输入 1–${limit} 字的原因`
          },
        })
        reason = result.value.trim()
      } else {
        await ElMessageBox.confirm(message, title, options)
      }

      let succeeded = 0
      let errorDetail = ''
      for (const target of targets) {
        try {
          await action.apply(target, reason)
          succeeded++
        } catch (error) {
          if (!errorDetail && error instanceof Error) errorDetail = error.message
        }
      }
      const failed = targets.length - succeeded
      if (failed) ElMessage.warning(`${action.label}成功 ${succeeded} 条，失败 ${failed} 条。${errorDetail || '请核对列表状态后重试。'}`)
      else ElMessage.success(`已${action.label} ${succeeded} 条记录`)
      cleared()
      await refresh()
    } catch {
      // Cancelling the dialog leaves the selection available.
    } finally {
      pending.value = false
    }
  }

  return { active, pending, table, selectedIds, visibleOperations, selectable, updateSelection, selectPage, toggleRow, cleared, toggle, run }
}
