<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ChatDotRound, Close, Delete, Promotion } from '@element-plus/icons-vue'
import { aiStream } from '@/api/ai'
import { aiAssistantOpen as open } from '@/composables/aiAssistantPanel'
import { useUserStore } from '@/stores/user'
import type { RoleKey } from '@/types/api'

/**
 * AI 求职助手浮窗（三端常驻）
 *
 * 🎤 答辩可讲（本组件对应文档里最"整块"的一个需求）：
 *   前端开发方案 §三/§六 要求「助手浮窗」——**三端常驻 + localStorage 持久化 +
 *   3 条预置场景提示词**，并且要和简历诊断、JD 生成共用同一条 AI 网关。
 *   这里把它做成挂在 `App.vue` 的 `<router-view>` **之外**的单例：
 *   ① 三端常驻：路由切换不重建实例，对话上下文不丢；
 *   ② 全局唯一：不会出现"每个页面各挂一个浮窗"的重复实例；
 *   ③ 与另两个 AI 能力共用 `aiStream()`——同一套 SSE 解析、同一套降级链、
 *      同一个「由 X 驱动」徽章。三个功能只是 prompt 不同，通信层完全复用。
 *
 * ⚠️ 三个容易写错的地方（都已处理）：
 *   ① **只持久化最近 10 条**：后端 `MAX_HISTORY` 只取末尾 10 条，
 *      多传无意义；同时避免 localStorage 无限膨胀。
 *   ② **只存 user/assistant 两种角色**：后端 `buildChatJob` 会把其他角色过滤掉
 *      （提示词注入防线）。前端也不该存 system。
 *   ③ **未登录不发请求**：`/ai/chat` 需要鉴权，未登录直接给登录引导，
 *      不要让它变成一条必然 401 的请求（这也是批次六踩过的"401 把用户踢走"的同类问题）。
 */

const STORAGE_KEY = 'ai-assistant-history'
const MAX_HISTORY = 10
/** 与后端 MAX_MESSAGE_LENGTH 对齐（超长会被截断，前端先截更自然） */
const MAX_LEN = 1000

interface ChatMsg {
  role: 'user' | 'assistant'
  content: string
}

/** 3 条预置场景提示词（文档要求） */
const PRESETS: Record<RoleKey, { label: string; text: string }[]> = {
  STUDENT: [
    { label: '简历优化', text: '结合我现在的简历，最该先改哪一处？' },
    { label: '投递分析', text: '我投了很多简历但没有回音，应该先检查什么？' },
    { label: '活动签到', text: '我已经报名校招活动了，什么时候能签到？' },
  ],
  COMPANY: [
    { label: '发布职位', text: '我的企业为什么还不能发布职位？' },
    { label: '投递质量', text: '结合本企业的投递质量，职位描述应该优先改哪里？' },
    { label: '校招活动', text: '怎么发布校招活动并查看报名和签到名单？' },
  ],
  TEACHER: [],
  ADMIN: [
    { label: '审核流程', text: '企业、职位和校招活动分别在哪里审核？' },
    { label: '数据看板', text: '数据看板的就业率怎么算？现在有多少投递和录用？' },
    { label: '模型排查', text: '已经选了免费优先，为什么 AI 仍然显示 Mock？' },
  ],
}

const INTRO: Record<RoleKey, string> = {
  STUDENT: '可以问我简历、投递进度、面试或校招活动。',
  COMPANY: '可以问我企业资质、职位发布、候选人、面试或校招活动。',
  TEACHER: '',
  ADMIN: '可以问我审核流程、用户管理、数据看板或 AI 设置。',
}

const userStore = useUserStore()
const route = useRoute()
const router = useRouter()
const onHelpPage = computed(() => route.name === 'help-center' || route.name === 'm-help-center')
const aboveJobActions = computed(() => /^\/m\/jobs\/\d+$/.test(route.path))
const presets = computed(() => userStore.roleKey ? PRESETS[userStore.roleKey] : [])
const intro = computed(() => userStore.roleKey ? INTRO[userStore.roleKey] : '登录后可咨询当前账号的业务和平台操作。')
const accountStorageKey = computed(() => {
  const user = userStore.profile
  return userStore.isLoggedIn && user ? `${STORAGE_KEY}:${user.roleKey}:${user.id}` : null
})

const input = ref('')
const streaming = ref(false)
const provider = ref('')
const messages = ref<ChatMsg[]>([])
const bodyEl = ref<HTMLElement>()
let controller: AbortController | null = null

/* ─────────── 持久化 ─────────── */
function load(key: string | null): ChatMsg[] {
  if (!key) return []
  try {
    const raw = localStorage.getItem(key)
    if (!raw) return []
    const parsed = JSON.parse(raw) as ChatMsg[]
    return (Array.isArray(parsed) ? parsed : [])
      // ⚠️ 只认 user/assistant——与后端白名单一致
      .filter((m) => m && (m.role === 'user' || m.role === 'assistant') && typeof m.content === 'string')
      .slice(-MAX_HISTORY)
  } catch {
    return []
  }
}

watch(messages, (items) => {
  const key = accountStorageKey.value
  if (!key) return
  try {
    const history = items.filter((message) => message.content).slice(-MAX_HISTORY)
    if (history.length) localStorage.setItem(key, JSON.stringify(history))
    else localStorage.removeItem(key)
  } catch {
    /* 隐私模式等场景忽略 */
  }
}, { deep: true })

watch(accountStorageKey, (key) => {
  stop()
  input.value = ''
  provider.value = ''
  messages.value = load(key)
  void scrollToEnd()
}, { immediate: true, flush: 'sync' })

/* ─────────── 滚动到底 ─────────── */
async function scrollToEnd() {
  await nextTick()
  if (bodyEl.value) bodyEl.value.scrollTop = bodyEl.value.scrollHeight
}

/* ─────────── 发送 ─────────── */
async function send(text?: string) {
  const content = (text ?? input.value).trim()
  if (!content) return
  if (streaming.value) return
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后再使用 AI 助手')
    return
  }

  if (userStore.roleKey === 'STUDENT' && /(帮我找|找一?份|搜|推荐|匹配).*(职位|实习|岗位|工作)/.test(content)) {
    input.value = ''
    open.value = false
    await router.push({ path: '/student/agent', query: { q: content.slice(0, 300) } })
    return
  }
  messages.value.push({ role: 'user', content: content.slice(0, MAX_LEN) })
  input.value = ''
  // 占位的助手气泡，流式内容往里追加
  messages.value.push({ role: 'assistant', content: '' })
  const reply = messages.value[messages.value.length - 1]

  streaming.value = true
  provider.value = ''
  const request = new AbortController()
  controller = request
  await scrollToEnd()
  if (controller !== request) return

  /** ⚠️ 只送最近 MAX_HISTORY 条，且排除刚加进去的空助手占位 */
  const history = messages.value
    .slice(0, -1)
    .slice(-MAX_HISTORY)
    .map((m) => ({ role: m.role, content: m.content }))

  try {
    await aiStream(
      '/ai/chat',
      { messages: history, page: route.path },
      {
        onProvider: (p) => {
          if (controller !== request) return
          provider.value = p
        },
        onDelta: (t) => {
          if (controller !== request) return
          reply.content += t
          scrollToEnd()
        },
        onDone: () => {
          if (controller !== request) return
          streaming.value = false
          controller = null
        },
        onError: (msg) => {
          if (controller !== request) return
          streaming.value = false
          controller = null
          // 失败时移除空气泡，避免留下一条空白记录
          if (!reply.content) messages.value = messages.value.filter((m) => m !== reply)
          ElMessage.error(msg || 'AI 助手暂时不可用')
        },
      },
      request.signal,
    )
  } catch {
    if (controller !== request) return
    streaming.value = false
    controller = null
    if (!reply.content) messages.value = messages.value.filter((m) => m !== reply)
  }
}

function stop() {
  controller?.abort()
  controller = null
  streaming.value = false
}

function clearAll() {
  if (streaming.value) stop()
  messages.value = []
  provider.value = ''
}

function onKeydown(e: KeyboardEvent) {
  // Enter 发送，Shift+Enter 换行
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    send()
  }
}

onBeforeUnmount(() => {
  stop()
  open.value = false
})

const hasHistory = computed(() => messages.value.length > 0)
</script>

<template>
  <!-- 浮窗按钮（三端常驻；管理端也有——助手对运营同样有用） -->
  <button v-show="!open && !onHelpPage && !route.meta.assistantInHeader" class="ai-fab" :class="{ 'above-job-actions': aboveJobActions }"
          type="button" @click="open = true">
    <el-icon :size="20"><ChatDotRound /></el-icon>
    <span class="ai-fab-label">AI 助手</span>
  </button>

  <!-- 对话面板 -->
  <transition name="ai-slide">
    <section v-show="open" class="ai-panel" aria-label="AI 平台助手">
      <header class="ai-head">
        <div class="ai-title">
          <span class="ai-dot" />
          <b>AI 平台助手</b>
          <span v-if="provider" class="ai-provider">{{ provider === 'MOCK' ? '平台规则问答（Mock）' : '由 ' + provider + ' 驱动' }}</span>
        </div>
        <div class="ai-head-actions">
          <router-link class="ai-help-link" :to="route.path.startsWith('/m/') ? '/m/help' : '/help'"
                       @click="open = false">帮助中心</router-link>
          <el-tooltip v-if="hasHistory" content="清空对话" placement="bottom">
            <el-icon class="ai-icon-btn" @click="clearAll"><Delete /></el-icon>
          </el-tooltip>
          <el-icon class="ai-icon-btn" @click="open = false"><Close /></el-icon>
        </div>
      </header>

      <div ref="bodyEl" class="ai-body">
        <!-- 空态：预置场景提示词 -->
        <div v-if="!hasHistory" class="ai-empty">
          <p class="ai-hi">
            {{ intro }}
          </p>
          <div class="ai-presets">
            <button
              v-for="p in presets"
              :key="p.label"
              type="button"
              class="ai-preset"
              @click="send(p.text)"
            >
              <span class="ai-preset-text">
                <b>{{ p.label }}</b>
                {{ p.text }}
              </span>
            </button>
          </div>
        </div>

        <!-- 消息流 -->
        <template v-else>
          <div v-for="(m, i) in messages" :key="i" class="ai-msg" :class="m.role">
            <div class="ai-bubble">
              <span v-if="m.content">{{ m.content }}</span>
              <span v-else class="ai-typing"><i /><i /><i /></span>
            </div>
          </div>
        </template>
      </div>

      <footer class="ai-foot">
        <textarea
          v-model="input"
          class="ai-input"
          rows="2"
          :maxlength="MAX_LEN"
          placeholder="问点什么…（Enter 发送，Shift+Enter 换行）"
          @keydown="onKeydown"
        />
        <div class="ai-foot-bar">
          <span class="ai-hint">对话记录按账号保存在此浏览器</span>
          <el-button v-if="streaming" size="small" @click="stop">停止生成</el-button>
          <el-button
            v-else
            type="primary"
            size="small"
            :icon="Promotion"
            :disabled="!input.trim()"
            @click="send()"
          >
            发送
          </el-button>
        </div>
      </footer>
    </section>
  </transition>
</template>

<style scoped lang="scss">
/* 浮窗按钮 */
.ai-fab {
  position: fixed;
  right: 22px;
  bottom: 26px;
  z-index: 2000;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 11px 16px;
  border: none;
  border-radius: 999px;
  color: #fff;
  font-size: 13.5px;
  cursor: pointer;
  background: var(--career-night);
  box-shadow: $shadow-lg;
  transition: transform 0.16s ease, box-shadow 0.16s ease;

  &:hover {
    transform: translateY(-2px);
    box-shadow: 0 10px 26px rgba($night, 0.24);
  }
}

/* 面板 */
.ai-panel {
  position: fixed;
  right: 22px;
  bottom: 26px;
  z-index: 2001;
  width: 380px;
  height: 540px;
  display: flex;
  flex-direction: column;
  background: #fff;
  border-radius: 14px;
  box-shadow: 0 18px 48px rgba(15, 23, 42, 0.22);
  overflow: hidden;
}

.ai-head {
  @include flex-between;
  gap: 8px;
  padding: 12px 14px;
  color: #fff;
  background: $ai-gradient;
}

.ai-title {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;

  b {
    font-size: 14px;
  }
}

.ai-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: $highlight;
  box-shadow: 0 0 0 3px rgba(74, 222, 128, 0.28);
}

.ai-provider {
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 10.5px;
  background: rgba(255, 255, 255, 0.22);
  border: 1px solid rgba(255, 255, 255, 0.35);
  white-space: nowrap;
}

.ai-head-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}
.ai-help-link {
  color: #fff;
  white-space: nowrap;
  font-size: 12px;
  text-decoration: underline;
  text-underline-offset: 3px;
}

.ai-icon-btn {
  padding: 10px;
  border-radius: 8px;
  cursor: pointer;
  font-size: 22px;        /* 超大图标 */
  width: 36px;            /* 固定宽度 */
  height: 36px;           /* 固定高度 */
  display: flex;          /* 居中对齐 */
  align-items: center;
  justify-content: center;

  &:hover {
    background: rgba(255, 255, 255, 0.25);
  }
}

/* 消息区 */
.ai-body {
  flex: 1;
  overflow-y: auto;
  padding: 14px;
  background: $bg-page;
}

.ai-empty {
  display: grid;
  gap: 12px;
}

.ai-hi {
  font-size: 13px;
  line-height: 1.85;
  color: $text-secondary;
}

.ai-presets {
  display: grid;
  gap: 8px;
}

.ai-preset {
  display: flex;
  gap: 10px;
  padding: 10px 12px;
  text-align: left;
  background: #fff;
  border: 1px solid $border;
  border-radius: 10px;
  cursor: pointer;
  transition: all 0.15s ease;

  &:hover {
    border-color: $primary;
    box-shadow: $shadow-sm;
  }
}

.ai-preset-text {
  font-size: 12.5px;
  line-height: 1.6;
  color: $text-secondary;

  b {
    display: block;
    margin-bottom: 2px;
    color: $ink;
    font-size: 12.5px;
  }
}

.ai-msg {
  display: flex;
  margin-bottom: 10px;

  &.user {
    justify-content: flex-end;
  }
}

.ai-bubble {
  max-width: 84%;
  padding: 9px 12px;
  border-radius: 12px;
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;

  .ai-msg.assistant & {
    background: #fff;
    color: $text-secondary;
    border: 1px solid $border-light;
    border-top-left-radius: 3px;
  }

  .ai-msg.user & {
    background: $primary;
    color: #fff;
    border-top-right-radius: 3px;
  }
}

/* 打字中三点动画 */
.ai-typing {
  display: inline-flex;
  gap: 4px;
  align-items: center;
  height: 14px;

  i {
    width: 5px;
    height: 5px;
    border-radius: 50%;
    background: $primary;
    opacity: 0.45;
    animation: ai-blink 1.1s infinite ease-in-out;

    &:nth-child(2) {
      animation-delay: 0.18s;
    }
    &:nth-child(3) {
      animation-delay: 0.36s;
    }
  }
}

@keyframes ai-blink {
  0%,
  70%,
  100% {
    opacity: 0.28;
    transform: translateY(0);
  }
  35% {
    opacity: 1;
    transform: translateY(-3px);
  }
}

/* 输入区 */
.ai-foot {
  padding: 10px 12px 12px;
  background: #fff;
  border-top: 1px solid $border-light;
}

.ai-input {
  width: 100%;
  padding: 8px 10px;
  font-size: 13px;
  font-family: inherit;
  line-height: 1.6;
  color: $ink;
  border: 1px solid $border;
  border-radius: 8px;
  resize: none;
  outline: none;
  transition: border-color 0.15s;

  &:focus {
    border-color: $primary;
  }
}

.ai-foot-bar {
  @include flex-between;
  margin-top: 8px;
}

.ai-hint {
  font-size: 11px;
  color: $text-muted;
}

/* 进出场动画 */
.ai-slide-enter-active,
.ai-slide-leave-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}

.ai-slide-enter-from,
.ai-slide-leave-to {
  opacity: 0;
  transform: translateY(12px) scale(0.98);
}

/* H5：全宽贴底，避免小屏上盖住内容 */
@media (max-width: $bp-md) {
  .ai-fab {
    right: 14px;
    bottom: calc(76px + env(safe-area-inset-bottom, 0px));
  }

  .ai-fab.above-job-actions { bottom: calc(166px + env(safe-area-inset-bottom, 0px)); }

  .ai-panel {
    right: 0;
    left: 0;
    bottom: 0;
    width: 100%;
    height: 78vh;
    border-radius: 14px 14px 0 0;
  }
}
</style>
