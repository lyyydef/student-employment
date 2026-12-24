<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { aiStream } from '@/api/ai'
import type { ApplicationVO } from '@/api/application'
import { INTERVIEW_ROUND_FOCUS } from '@/api/interview'
import { useUserStore } from '@/stores/user'

type Stage = 'QUESTION' | 'FOLLOW_UP' | 'REPORT'
type Turn = { question: string; answer: string }
type Summary = { id: number; at: number; round: string; report: string; turns: Turn[] }

const props = defineProps<{ application: ApplicationVO | null }>()
const visible = defineModel<boolean>({ required: true })
const store = useUserStore()
const rounds = ['SCREENING', 'TECHNICAL', 'FINAL'] as const
const roundLabels = ['初试', '复试', '终面']
const round = ref<(typeof rounds)[number]>('SCREENING')
const difficulty = ref('STANDARD')
const minutes = ref(10)
const question = ref('')
const answer = ref('')
const turns = ref<Turn[]>([])
const history = ref<Summary[]>([])
const report = ref('')
const response = ref('')
const pending = ref<Stage | null>(null)
const error = ref('')
const deadline = ref(0)
const now = ref(Date.now())
let controller: AbortController | null = null
let timer: ReturnType<typeof setInterval> | undefined

const focus = computed(() => INTERVIEW_ROUND_FOCUS[rounds.indexOf(round.value)])
const key = computed(() => store.profile && props.application
  ? `campus-interview-practice:${store.profile.id}:${props.application.id}` : '')
const seconds = computed(() => Math.max(0, Math.ceil((deadline.value - now.value) / 1000)))
const remaining = computed(() => `${Math.floor(seconds.value / 60)}:${String(seconds.value % 60).padStart(2, '0')}`)
const expired = computed(() => deadline.value > 0 && seconds.value === 0)
const inProgress = computed(() => !!question.value && !report.value)
const preparedTurns = computed(() => question.value && answer.value.trim()
  ? [...turns.value, { question: question.value, answer: answer.value.trim() }] : turns.value)

function stop() {
  controller?.abort()
  controller = null
  pending.value = null
  response.value = ''
}

function clearSession() {
  stop()
  question.value = ''
  answer.value = ''
  turns.value = []
  report.value = ''
  deadline.value = 0
  error.value = ''
}

watch(visible, (open) => {
  clearSession()
  if (open && key.value) {
    try {
      history.value = JSON.parse(localStorage.getItem(key.value) || '[]') as Summary[]
    } catch {
      history.value = []
    }
  } else {
    history.value = []
  }
})

function startClock() {
  now.value = Date.now()
  deadline.value = now.value + minutes.value * 60_000
}

function stream(stage: Stage) {
  const application = props.application
  if (!application || pending.value) return
  const completed = stage === 'QUESTION' ? [] : preparedTurns.value.slice(0, 5)
  const request = new AbortController()
  controller = request
  pending.value = stage
  response.value = ''
  error.value = ''
  void aiStream('/ai/interview-practice', {
    applicationId: application.id, stage, round: round.value, difficulty: difficulty.value, history: completed,
  }, {
    onDelta(text) { if (controller === request) response.value += text },
    onDone() {
      if (controller !== request) return
      const text = response.value.trim()
      stop()
      if (!text) {
        error.value = '未收到练习内容，请重试'
        return
      }
      if (stage === 'REPORT') {
        report.value = text
        turns.value = completed
        history.value = [{
          id: Date.now(), at: Date.now(), round: roundLabels[rounds.indexOf(round.value)] ?? '',
          report: text, turns: completed,
        }, ...history.value].slice(0, 8)
        if (key.value) {
          try { localStorage.setItem(key.value, JSON.stringify(history.value)) }
          catch { error.value = '本次报告可查看，浏览器存储不足，暂未保存到练习历史。' }
        }
        return
      }
      turns.value = completed
      question.value = text
      answer.value = ''
      if (stage === 'QUESTION') startClock()
    },
    onError(message) {
      if (controller !== request) return
      stop()
      error.value = message
    },
  }, request.signal)
}

function submitAnswer() {
  if (!answer.value.trim()) return
  stream(expired.value || preparedTurns.value.length >= 5 ? 'REPORT' : 'FOLLOW_UP')
}

function viewHistory(session: Summary) {
  clearSession()
  turns.value = session.turns
  report.value = session.report
  round.value = rounds[roundLabels.indexOf(session.round)] ?? 'SCREENING'
}

function retryLastQuestion() {
  const last = turns.value.at(-1)
  if (!last) return
  clearSession()
  question.value = last.question
  startClock()
}

onMounted(() => { timer = setInterval(() => { if (deadline.value) now.value = Date.now() }, 1000) })
onBeforeUnmount(() => {
  clearInterval(timer)
  stop()
})
</script>

<template>
  <el-dialog v-model="visible" :title="'面试练习 · ' + (application?.jobTitle || '')"
             width="min(660px, calc(100% - 24px))" append-to-body destroy-on-close>
    <div class="practice-session">
      <div v-if="!inProgress && !report" class="practice-setup">
        <label>轮次
          <el-select v-model="round" :disabled="!!pending" aria-label="练习轮次">
            <el-option v-for="(item, index) in rounds" :key="item" :value="item" :label="roundLabels[index]" />
          </el-select>
        </label>
        <label>难度
          <el-select v-model="difficulty" :disabled="!!pending" aria-label="练习难度">
            <el-option label="入门" value="BASIC" /><el-option label="标准" value="STANDARD" /><el-option label="进阶" value="CHALLENGE" />
          </el-select>
        </label>
        <label>时长
          <el-select v-model="minutes" :disabled="!!pending" aria-label="练习时长">
            <el-option v-for="value in [5, 10, 15]" :key="value" :label="value + ' 分钟'" :value="value" />
          </el-select>
        </label>
        <p>{{ focus?.detail }}</p>
        <el-button type="primary" :loading="pending === 'QUESTION'" @click="stream('QUESTION')">开始练习</el-button>
      </div>
      <el-alert v-if="error" type="warning" :title="error" :closable="false" />
      <div v-if="inProgress" class="practice-session">
        <div class="practice-clock">
          <b>第 {{ turns.length + 1 }} / 5 题</b>
          <el-tag :type="expired ? 'warning' : 'info'">{{ expired ? '时间到，可提交当前回答' : '剩余 ' + remaining }}</el-tag>
        </div>
        <p class="practice-text">{{ question }}</p>
        <el-input v-model="answer" type="textarea" :rows="4" maxlength="750" show-word-limit
                  aria-label="练习回答" placeholder="写下你的回答，可举例说明做法和结果" :disabled="!!pending" />
        <div class="practice-actions">
          <el-button :disabled="!!pending || !preparedTurns.length" @click="stream('REPORT')">结束并生成报告</el-button>
          <el-button type="primary" :loading="!!pending" :disabled="!answer.trim()" @click="submitAnswer">
            {{ expired || preparedTurns.length >= 5 ? '提交并生成报告' : '提交回答并追问' }}
          </el-button>
        </div>
      </div>
      <p v-if="pending" class="practice-text" role="status">{{ response || (pending === 'REPORT' ? '正在整理练习报告…' : '正在生成问题…') }}</p>
      <section v-if="report">
        <h3>练习报告</h3>
        <p class="practice-text">{{ report }}</p>
        <div class="practice-actions">
          <el-button @click="clearSession">再开一场</el-button>
          <el-button type="primary" @click="retryLastQuestion">重练最后一题</el-button>
        </div>
      </section>
      <details v-if="turns.length">
        <summary>查看本场问答（{{ turns.length }}）</summary>
        <article v-for="(turn, index) in turns" :key="index">
          <p><b>{{ turn.question }}</b></p><p class="practice-text">{{ turn.answer }}</p>
        </article>
      </details>
      <details v-if="history.length && !inProgress && !pending">
        <summary>本机练习历史（{{ history.length }}）</summary>
        <el-button v-for="session in history" :key="session.id" link @click="viewHistory(session)">
          {{ new Date(session.at).toLocaleString() }} · {{ session.round }} · {{ session.turns.length }} 题
        </el-button>
      </details>
    </div>
  </el-dialog>
</template>

<style scoped>
.practice-session { display: grid; gap: 14px; }
.practice-setup { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.practice-setup label { display: grid; gap: 5px; }
.practice-setup p { grid-column: 1 / -1; margin: 0; }
.practice-clock, .practice-actions { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 8px; }
.practice-actions :deep(.el-button) { margin: 0; }
.practice-text { margin: 0; padding: 10px; background: var(--career-surface-muted, #f2f7fa); border-radius: 6px; white-space: pre-wrap; }
summary { cursor: pointer; }
</style>
