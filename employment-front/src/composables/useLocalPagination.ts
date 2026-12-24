/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { computed, ref, watch, type Ref } from 'vue'

export function useLocalPagination<T>(rows: Readonly<Ref<T[]>>, initialSize = 10) {
  const page = ref(1)
  const size = ref(initialSize)
  const pageCount = computed(() => Math.max(1, Math.ceil(rows.value.length / size.value)))
  const shown = computed(() => rows.value.slice((page.value - 1) * size.value, page.value * size.value))
  const props = computed(() => ({ currentPage: page.value, pageSize: size.value, total: rows.value.length }))

  watch(pageCount, (count) => { page.value = Math.min(count, page.value) })

  function changeSize(value: number) {
    page.value = 1
    size.value = value
  }

  return { page, size, shown, props, changeSize }
}
