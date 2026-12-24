<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { InfoFilled, MagicStick } from '@element-plus/icons-vue'
import { toResumeForm, type ResumeVO } from '@/api/resume'
import { aiStream } from '@/api/ai'

const props = defineProps<{ resume: ResumeVO | null }>()
const current = computed(() => props.resume)
const currentForm = computed(() => current.value ? toResumeForm(current.value) : null)
/* ── ✨ AI 简历诊断（诊断当前展示的简历）── */
const aiVisible = ref(false)
const confirmVisible = ref(false)
const aiOutput = ref('')
const aiProvider = ref('')
const aiRunning = ref(false)
const aiError = ref('')
let aiController: AbortController | null = null

const canDiagnose = computed(
  () => !!current.value && currentForm.value!.education.length + currentForm.value!.projects.length + currentForm.value!.skills.length > 0,
)

function openAi() {
  if (!current.value) {
    ElMessage.warning('请先创建简历再进行 AI 诊断')
    return
  }
  if (!canDiagnose.value) {
    ElMessage.warning('请先填写并保存简历，再进行 AI 诊断')
    return
  }
  confirmVisible.value = true
}

function confirmAi() {
  confirmVisible.value = false
  aiVisible.value = true
  startAi()
}

function startAi() {
  stopAi()
  aiOutput.value = ''
  aiProvider.value = ''
  aiError.value = ''
  aiRunning.value = true
  aiController = new AbortController()

  aiStream(
    '/ai/resume/diagnosis',
    { resumeId: current.value?.id ?? null },
    {
      onProvider: (p) => {
        aiProvider.value = p
      },
      onDelta: (t) => {
        aiOutput.value += t
      },
      onDone: () => {
        aiRunning.value = false
      },
      onError: (msg) => {
        aiRunning.value = false
        aiError.value = msg
      },
    },
    aiController.signal,
  )
}

function stopAi() {
  aiController?.abort()
  aiRunning.value = false
}


onBeforeUnmount(stopAi)
defineExpose({ open: openAi })
</script>

<template>
    <!-- ══════ AI 诊断前置确认对话框 ══════ -->
    <el-dialog
      v-model="confirmVisible"
      title="AI 简历诊断"
      width="420px"
      align-center
      :close-on-click-modal="false"
    >
      <div class="confirm-body">
        <el-icon class="confirm-icon" color="var(--primary)"><InfoFilled /></el-icon>
        <div class="confirm-text">
          <p>AI 将读取你<strong>已保存</strong>的简历「{{ current?.title }}」进行诊断。</p>
          <p class="muted">未保存的改动不会参与分析。</p>
          <p>是否继续？</p>
        </div>
      </div>
      <template #footer>
        <el-button @click="confirmVisible = false">先去保存</el-button>
        <el-button type="primary" :icon="MagicStick" @click="confirmAi">开始诊断</el-button>
      </template>
    </el-dialog>

    <!-- ══════ AI 诊断对话框 ══════ -->
    <el-dialog
      v-model="aiVisible"
      title="✨ AI 简历诊断"
      width="680px"
      align-center
      :close-on-click-modal="false"
      @closed="stopAi"
    >
      <div class="ai-head">
        <span v-if="aiProvider" class="ai-badge">由 {{ aiProvider }} 驱动</span>
        <span class="ai-state">
          <template v-if="aiRunning">诊断中…</template>
          <template v-else-if="aiError">诊断失败</template>
          <template v-else>诊断完成</template>
        </span>
      </div>

      <el-alert v-if="aiError" type="error" :closable="false" show-icon :title="aiError" class="mb12" />

      <div class="ai-output">
        <template v-if="aiOutput">{{ aiOutput }}</template>
        <span v-else-if="aiRunning" class="ai-waiting">正在读取简历并生成报告…</span>
        <span v-else class="ai-waiting">暂无输出</span>
        <span v-if="aiRunning" class="ai-cursor">▌</span>
      </div>

      <template #footer>
        <el-button v-if="aiRunning" @click="stopAi">停止生成</el-button>
        <template v-else>
          <el-button @click="aiVisible = false">关闭</el-button>
          <el-button type="primary" :icon="MagicStick" @click="startAi">重新诊断</el-button>
        </template>
      </template>
    </el-dialog>

</template>

<style scoped lang="scss">
.mb12 { margin-bottom: 12px; }
/* AI 输出 */
.ai-head {
  @include flex-between;
  margin-bottom: 12px;
}

.ai-state {
  font-size: 12.5px;
  color: $text-secondary;
}

.ai-output {
  min-height: 300px;
  max-height: 46vh;
  overflow: auto;
  padding: 18px;
  border: 1px solid $border;
  border-radius: $radius-sm;
  background: $bg-page;
  font-size: 14px;
  line-height: 2;
  white-space: pre-wrap;
  color: $ink;
}

.ai-waiting {
  color: $text-muted;
}

.confirm-body {
  display: flex;
  align-items: flex-start;
  gap: 14px;

  .confirm-icon {
    flex-shrink: 0;
    font-size: 28px;
    margin-top: 2px;
  }

  .confirm-text {
    font-size: 14px;
    line-height: 1.8;
    color: $ink;

    p {
      margin: 0;
    }

    .muted {
      color: $text-muted;
      font-size: 12.5px;
    }
  }
}
</style>
