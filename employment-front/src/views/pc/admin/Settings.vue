<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Check, MagicStick, Refresh, Warning } from '@element-plus/icons-vue'
import { adminAiApi, adminApi, type AiMode, type AiProviderState } from '@/api/admin'
import { formatFromNow } from '@/utils/format'

/**
 * 系统设置（AI 模型热切换 + 公告发布）
 *
 * 🎤 答辩可讲（本批次最有记忆点的互动）：
 *   管理端点一下"切到 MOCK"，**学生端不用刷新**，下一次发起 AI 诊断的徽章就变成
 *   MOCK 驱动——因为网关模式是服务端 AtomicReference 内存态，PUT 即生效、无需重启。
 *   反过来把 DeepSeek Key 配错，学生端徽章会自动变 MIMO（双厂商容灾），
 *   两者都不可用时落到 Mock。答辩现场可以现场演这三个状态。
 *
 * ⚠️ 可用性前置校验：未配置 Key 的厂商会灰显，点了给 warning 提示而不是
 *    真的切过去——否则用户会得到一个"切了但永远失败"的模式，体验很差。
 */
const loading = ref(false)
const switching = ref<string | null>(null)
const provider = ref<AiProviderState | null>(null)
const lastSwitchAt = ref<string | null>(null)

/** 四种模式卡片（顺序即演示推荐顺序：AUTO → 单厂商 → MOCK） */
const MODES: {
  value: AiMode
  label: string
  desc: string
  icon: string
  tone: 'accent' | 'primary' | 'warning' | 'info'
}[] = [
  {
    value: 'AUTO',
    label: '自动（降级链）',
    desc: 'DeepSeek → MiMo → SenseNova → Mock，首 token 前失败自动切换，客户端无感',
    icon: '🔀',
    tone: 'accent',
  },
  {
    value: 'FREE_FIRST',
    label: '免费优先',
    desc: 'SenseNova → GLM → 魔搭 → Mock；不会调用付费方案里的 DeepSeek 或 MiMo',
    icon: '💰',
    tone: 'accent',
  },
  {
    value: 'DEEPSEEK',
    label: '固定 DeepSeek',
    desc: '强制走主厂商，失败即报错（不再降级）——用于对比验证',
    icon: '🟦',
    tone: 'primary',
  },
  {
    value: 'MIMO',
    label: '固定小米 MiMo',
    desc: '强制走备用厂商，失败即报错——用于验证双厂商独立可用',
    icon: '🟪',
    tone: 'primary',
  },
  {
    value: 'SENSENOVA',
    label: '固定 SenseNova',
    desc: '日日新 6.8 Flash Lite，已关闭思考，回答会直接出现',
    icon: '🟩',
    tone: 'accent',
  },
  {
    value: 'MOCK',
    label: '固定 Mock（本地模拟）',
    desc: '不调用任何外部 API，真流式打字机输出，断网也能演示',
    icon: '🧪',
    tone: 'warning',
  },
]

const currentMode = computed(() => provider.value?.mode ?? 'FREE_FIRST')
const available = computed(() => provider.value?.available ?? {})

/** 某个模式是否可用（AUTO/FREE_FIRST 恒可用；单厂商取决于是否配了 Key；MOCK 恒可用） */
function modeEnabled(mode: AiMode): boolean {
  if (mode === 'AUTO' || mode === 'FREE_FIRST' || mode === 'MOCK') return true
  return available.value[mode] === true
}

/** 不可用原因 */
function disabledReason(mode: AiMode): string {
  if (modeEnabled(mode)) return ''
  return `未配置 ${mode} 的 API Key，无法切换（请在后端 .env.local 注入后重启）`
}

async function load() {
  loading.value = true
  try {
    provider.value = await adminAiApi.getProvider()
  } catch {
    /* request 层已提示 */
  } finally {
    loading.value = false
  }
}

async function switchMode(mode: AiMode) {
  if (!modeEnabled(mode)) {
    ElMessage.warning(disabledReason(mode))
    return
  }
  if (mode === currentMode.value) {
    ElMessage.info(`当前已是「${mode}」模式`)
    return
  }
  switching.value = mode
  try {
    await adminAiApi.setProvider(mode)
    await load()
    lastSwitchAt.value = new Date().toISOString()
    ElMessage.success(`已切换到 ${mode}，立即生效（无需重启，学生端下次调用即生效）`)
  } catch {
    /* request 层已提示 */
  } finally {
    switching.value = null
  }
}

/* ══════════ 公告发布 ══════════ */
const noticeForm = reactive({ title: '', content: '' })
const publishing = ref(false)

async function publish() {
  const title = noticeForm.title.trim()
  const content = noticeForm.content.trim()
  if (!title) {
    ElMessage.warning('请填写公告标题')
    return
  }
  if (!content) {
    ElMessage.warning('请填写公告内容')
    return
  }
  publishing.value = true
  try {
    await adminApi.publishAnnouncement({ title, content })
    ElMessage.success('公告已发布，门户首页与公告接口立即可见')
    noticeForm.title = ''
    noticeForm.content = ''
  } catch {
    /* request 层已提示 */
  } finally {
    publishing.value = false
  }
}

/** 厂商就绪概览（供顶部状态条） */
const vendorList = computed(() =>
  ['DEEPSEEK', 'MIMO', 'SENSENOVA', 'GLM', 'MODELSCOPE'].map((name) => ({
    name,
    ready: available.value[name] === true,
  })),
)

onMounted(load)
</script>

<template>
  <div v-loading="loading" class="settings">
    <div class="toolbar">
      <div class="left">
        <h2>系统设置</h2>
        <span class="sub">AI 模型热切换即时生效，无需重启后端</span>
      </div>
      <el-button :icon="Refresh" @click="load">刷新状态</el-button>
    </div>

    <!-- 厂商就绪状态条 -->
    <div class="status-bar">
      <div class="sb-item">
        <span class="sb-label">当前模式</span>
        <el-tag type="success" effect="dark" size="large">{{ currentMode }}</el-tag>
      </div>
      <el-divider direction="vertical" />
      <div v-for="v in vendorList" :key="v.name" class="sb-item">
        <span class="sb-label">{{ v.name }}</span>
        <el-tag :type="v.ready ? 'success' : 'info'" effect="plain" size="small">
          {{ v.ready ? '已配置 Key' : '未配置' }}
        </el-tag>
      </div>
      <el-divider direction="vertical" />
      <div class="sb-item">
        <span class="sb-label">最近切换</span>
        <span class="sb-value">{{ lastSwitchAt ? formatFromNow(lastSwitchAt) : '本次会话未切换' }}</span>
      </div>
    </div>

    <!-- ══════ AI 模型热切换 ══════ -->
    <el-card shadow="never" class="panel">
      <template #header>
        <div class="panel-head">
          <b><el-icon><MagicStick /></el-icon>AI 模型热切换</b>
          <span class="note">六种模式 · 未配置 Key 的厂商不可选</span>
        </div>
      </template>

      <el-row :gutter="14">
        <el-col v-for="m in MODES" :key="m.value" :xs="24" :sm="12" :md="6">
          <div
            class="mode-card"
            :class="{
              active: currentMode === m.value,
              disabled: !modeEnabled(m.value),
              [m.tone]: true,
            }"
            @click="switchMode(m.value)"
          >
            <div class="mc-top">
              <span class="mc-icon">{{ m.icon }}</span>
              <el-icon v-if="currentMode === m.value" class="mc-check"><Check /></el-icon>
              <el-icon v-else-if="!modeEnabled(m.value)" class="mc-warn"><Warning /></el-icon>
            </div>
            <b class="mc-label">{{ m.label }}</b>
            <p class="mc-desc">{{ m.desc }}</p>
            <el-button
              size="small"
              :type="currentMode === m.value ? 'success' : 'primary'"
              :plain="currentMode !== m.value"
              :disabled="!modeEnabled(m.value)"
              :loading="switching === m.value"
              class="mc-btn"
              @click.stop="switchMode(m.value)"
            >
              <template v-if="currentMode === m.value">当前使用中</template>
              <template v-else-if="!modeEnabled(m.value)">未配置 Key</template>
              <template v-else>切换到此模式</template>
            </el-button>
          </div>
        </el-col>
      </el-row>

      <el-alert type="info" :closable="false" show-icon class="mt16" title="演示建议">
        <template #default>
          <p>① 切到 <b>MOCK</b> → 到学生端发起 AI 简历诊断，徽章显示「由 MOCK 驱动」（无需刷新页面）；</p>
          <p>② 切回 <b>AUTO</b> → 再诊断一次，徽章变「由 DEEPSEEK 驱动」；</p>
          <p>
            ③ 若把后端 DeepSeek Key 改错并重启，徽章会依次降到 <b>MIMO</b>、<b>SENSENOVA</b>，
            最后才落回 MOCK。
          </p>
        </template>
      </el-alert>
    </el-card>

    <!-- ══════ 公告发布 ══════ -->
    <el-card shadow="never" class="panel">
      <template #header>
        <div class="panel-head">
          <b>📢 发布公告</b>
          <span class="note">发布后门户首页「平台公告」区立即可见</span>
        </div>
      </template>

      <el-form label-width="70px">
        <el-form-item label="标题" required>
          <!-- ⚠️ 上限对齐文档/后端：title 200 字（早期误写成 100，长标题录不进去） -->
          <el-input v-model="noticeForm.title" maxlength="200" show-word-limit placeholder="公告标题" />
        </el-form-item>
        <el-form-item label="内容" required>
          <el-input
            v-model="noticeForm.content"
            type="textarea"
            :rows="5"
            maxlength="10000"
            show-word-limit
            placeholder="公告正文，支持换行"
          />
        </el-form-item>
        <el-button type="primary" :loading="publishing" @click="publish">发布公告</el-button>
      </el-form>
    </el-card>

    <!-- ══════ 运行信息 ══════ -->
    <el-card shadow="never" class="panel">
      <template #header><b>ℹ️ 运行信息</b></template>
      <div class="rows">
        <div class="row"><span>AI 网关</span><b>Spring WebClient 手写网关（双厂商 + Mock 降级链）</b></div>
        <div class="row"><span>SSE 载体</span><b>StreamingResponseBody（直写 OutputStream）</b></div>
        <div class="row"><span>统计数据</span><b>Caffeine 本地缓存，5 分钟过期</b></div>
        <div class="row"><span>模型限流</span><b>每用户 10 次/分钟（滑动窗口）+ 每 IP 60 次/分钟</b></div>
        <div class="row"><span>通知推送</span><b>WebSocket 单向推送未读红点 + 站内信落库</b></div>
      </div>
    </el-card>
  </div>
</template>

<style scoped lang="scss">
.toolbar {
  @include flex-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 14px;

  h2 {
    font-size: 18px;
    color: $ink;
  }

  .sub {
    font-size: 12.5px;
    color: $text-muted;
  }
}

/* 状态条 */
.status-bar {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  padding: 12px 18px;
  margin-bottom: 16px;
  border-radius: $radius;
  background: $surface;
  border: 1px solid $border;
}

.sb-item {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sb-label {
  font-size: 12.5px;
  color: $text-secondary;
}

.sb-value {
  font-size: 13px;
  color: $ink;
}

.panel {
  @include card;

  & + .panel {
    margin-top: 16px;
  }

  :deep(.el-card__header) {
    padding: 14px 18px;
    border-bottom: 1px solid $border-light;
  }

  :deep(.el-card__body) {
    padding: 18px;
  }
}

.panel-head {
  @include flex-between;
  gap: 10px;

  b {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    font-size: 14.5px;
    color: $ink;
  }

  .note {
    font-size: 11.5px;
    color: $text-muted;
  }
}

/* 模式卡片 */
.mode-card {
  @include card;
  position: relative;
  padding: 16px;
  cursor: pointer;
  transition: all 0.16s ease;
  height: 100%;
  display: flex;
  flex-direction: column;

  &:hover:not(.disabled) {
    border-color: $primary;
    box-shadow: $shadow;
    transform: translateY(-2px);
  }

  &.active {
    border-color: $accent;
    background: linear-gradient(160deg, $surface, #fff 65%);
    box-shadow: $shadow;
  }

  &.disabled {
    cursor: not-allowed;
    opacity: 0.6;
    background: $bg-page;
  }
}

.mc-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.mc-icon {
  font-size: 22px;
  line-height: 1;
}

.mc-check {
  color: $accent;
  font-size: 18px;
}

.mc-warn {
  color: $warning;
  font-size: 18px;
}

.mc-label {
  display: block;
  margin-top: 10px;
  font-size: 14px;
  color: $ink;
}

.mc-desc {
  flex: 1;
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.75;
  color: $text-secondary;
  min-height: 63px;
}

.mc-btn {
  margin-top: 12px;
  width: 100%;
}

.mt16 {
  margin-top: 16px;
}

:deep(.el-alert__content p) {
  font-size: 12.5px;
  line-height: 1.9;
  margin: 0;

  b {
    color: $primary;
  }
}

/* 运行信息 */
.rows {
  display: grid;
  gap: 12px;
}

.row {
  display: flex;
  gap: 12px;
  font-size: 13px;

  > span {
    width: 88px;
    flex-shrink: 0;
    color: $text-secondary;
  }

  b {
    color: $ink;
    font-weight: 500;
  }
}
</style>
