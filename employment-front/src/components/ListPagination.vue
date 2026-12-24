<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
withDefaults(defineProps<{
  currentPage: number
  pageSize: number
  total: number
  pageSizes?: number[]
  disabled?: boolean
}>(), {
  pageSizes: () => [10, 20, 50, 100],
})

defineEmits<{
  'current-change': [page: number]
  'size-change': [size: number]
}>()
</script>

<template>
  <el-pagination
    :current-page="currentPage"
    :page-size="pageSize"
    :page-sizes="pageSizes"
    :total="total"
    :pager-count="5"
    :disabled="disabled"
    layout="total, sizes, prev, pager, next, jumper"
    background
    @current-change="$emit('current-change', $event)"
    @size-change="$emit('size-change', $event)"
  />
</template>

<style scoped>
.el-pagination {
  flex-wrap: wrap;
  justify-content: center;
  row-gap: 8px;
}
</style>
