<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { aiStream } from '@/api/ai'

const props = defineProps<{ jobId: number }>()
const open = ref(false)
const round = ref<'TECHNICAL' | 'COMPREHENSIVE'>('TECHNICAL')
const provider = ref('')
const text = ref('')
const error = ref('')
const busy = ref(false)
let pending: AbortController | undefined

function stop() {
  pending?.abort()
  pending = undefined
  busy.value = false
}

async function generate() {
  stop()
  const request = new AbortController()
  pending = request
  busy.value = true
  provider.value = ''
  text.value = ''
  error.value = ''
  try {
    await aiStream('/ai/interview-questions', { jobId: props.jobId, round: round.value }, {
      onProvider: (name) => { if (pending === request) provider.value = name },
      onDelta: (delta) => { if (pending === request) text.value += delta },
      onError: (message) => { if (pending === request) error.value = message },
    }, request.signal)
  } finally {
    if (pending === request) stop()
  }
}

watch(open, (value) => { if (!value) stop() })
watch(() => props.jobId, () => {
  stop()
  open.value = false
  text.value = ''
  error.value = ''
  provider.value = ''
})
onBeforeUnmount(stop)
</script>

<template>
  <el-button @click="open = true">AI 面试出题</el-button>
  <el-dialog v-model="open" title="AI 面试出题" width="min(700px, calc(100% - 32px))" append-to-body>
    <div class="question-controls">
      <label>
        面试类型
        <select v-model="round" :disabled="busy">
          <option value="TECHNICAL">技术面</option>
          <option value="COMPREHENSIVE">综合面</option>
        </select>
      </label>
      <el-button v-if="busy" @click="stop">停止生成</el-button>
      <el-button v-else type="primary" @click="generate">{{ text ? '重新出题' : '生成题目' }}</el-button>
    </div>
    <p class="question-hint">使用已保存的岗位描述和任职要求，生成问题、追问和观察要点。</p>
    <p v-if="provider === 'MOCK'" class="question-hint">当前结果由本地示例生成。</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="busy && !text" role="status">正在生成题目…</p>
    <pre v-if="text" class="question-text" aria-label="面试参考题">{{ text }}</pre>
  </el-dialog>
</template>

<style scoped>
.question-controls { display: flex; gap: 12px; flex-wrap: wrap; align-items: center; }
.question-controls label { display: flex; gap: 8px; align-items: center; }
.question-controls select {
  border: 1px solid var(--career-line); border-radius: 7px; padding: 7px;
  color: var(--career-ink); background: white; font: inherit;
}
.question-hint { color: var(--career-muted); margin-top: 12px; }
.question-text { white-space: pre-wrap; overflow-wrap: anywhere; font: inherit; line-height: 1.75; }
</style>
