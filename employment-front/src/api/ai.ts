/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * AI 网关前端接入层（SSE 流式）
 *
 * 🎤 答辩可讲：浏览器原生 EventSource 只支持 GET 且无法携带 Authorization
 * 请求头，而 AI 三个端点均为 POST + JWT 鉴权——因此用 fetch + ReadableStream
 * 手写 SSE 协议解析（逐帧解析 data: / event: 协议）。
 *
 * 帧协议（与后端 AiGatewayService 逐帧对应）：
 *   data: {"provider":"DEEPSEEK"}  ← 首帧：本次实际服务方（降级后前端展示"由 X 驱动"徽章）
 *   data: {"delta":"建议你"}        ← 增量文本（打字机效果的数据源）
 *   data: [DONE]                   ← 正常结束
 *   event: error + data: {...}     ← 降级链全部失败 / 流中途中断
 *
 * ⚠️ 错误体识别（批次三文档的补丁，这里一次到位）：
 *   AiController 的 @ExceptionHandler(AiException.class) 返回的是 **JSON**
 *   而不是 SSE 流（HTTP 200 或 400，取决于是否按文档建议改成 ResponseEntity）。
 *   因此连接后必须先看 Content-Type：
 *     - application/json → 按业务错误体解析并透出后端 message
 *       （如"请先完善简历后，再使用 AI 简历诊断"、"AI 功能每分钟限用 10 次"）
 *     - text/event-stream → 正常进入逐帧解析
 *   否则会表现为"HTTP 200 但一个字都没有"的静默失败。
 */
export type AiEndpoint =
  | '/ai/resume/diagnosis'
  | '/ai/job-description'
  | '/ai/job-description/revise'
  | '/ai/job-fit'
  | '/ai/interview-practice'
  | '/ai/interview-questions'
  | '/ai/chat'

export interface AiStreamHandlers {
  /** 首帧：实际服务方（DEEPSEEK / MIMO / MOCK），用于渲染降级徽章 */
  onProvider?: (provider: string) => void
  /** 增量文本（打字机数据源） */
  onDelta?: (text: string) => void
  /** 正常结束 */
  onDone?: () => void
  /** 失败（网络 / 限流 / 角色不足 / 降级链全灭 / 流中断） */
  onError?: (msg: string) => void
}

const API_BASE = import.meta.env.VITE_API_BASE || '/api/v1'
const AI_BASE = import.meta.env.VITE_AI_BASE || API_BASE

function safeParse(raw: string): Record<string, unknown> {
  try {
    const v = JSON.parse(raw) as unknown
    return v && typeof v === 'object' ? (v as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}

/**
 * 发起一次 AI 流式请求
 * @param endpoint AI 端点（不含 API 前缀）
 * @param body 请求体（诊断端点传 {} 即可，后端自读简历拼 prompt）
 * @param handlers 回调集合
 * @param signal AbortController.signal —— 用户点"停止生成"时中断
 */
export async function aiStream(
  endpoint: AiEndpoint,
  body: unknown,
  handlers: AiStreamHandlers,
  signal?: AbortSignal,
): Promise<void> {
  let resp: Response
  try {
    resp = await fetch(`${AI_BASE}${endpoint}`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        Authorization: `Bearer ${localStorage.getItem('accessToken') ?? ''}`,
      },
      body: JSON.stringify(body ?? {}),
      signal,
    })
  } catch (e) {
    // 用户主动中止不算错误
    if ((e as Error)?.name === 'AbortError') return
    handlers.onError?.('网络异常，AI 服务连接失败')
    return
  }

  // ⚠️ 业务异常以 JSON 体返回（而非 SSE 流）——按 Content-Type 识别并透出 message
  const contentType = resp.headers.get('content-type') ?? ''
  if (contentType.includes('application/json')) {
    const payload = (await resp.json().catch(() => null)) as { message?: string } | null
    handlers.onError?.(payload?.message || `AI 服务返回异常（HTTP ${resp.status}）`)
    return
  }

  if (!resp.ok || !resp.body) {
    // 兜底：非 JSON 也非流（如 401 的 REST 信封、网关 502）
    let msg = `AI 服务不可用（HTTP ${resp.status}）`
    try {
      const payload = (await resp.clone().json()) as { message?: string }
      if (payload?.message) msg = payload.message
    } catch {
      /* 无 body 则保留默认文案 */
    }
    handlers.onError?.(msg)
    return
  }

  const reader = resp.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let finished = false

  /**
   * 统一收尾：无论走 [DONE]、error 帧还是连接提前结束，都只回调一次 onDone，
   * 并释放底层连接。
   */
  const finish = () => {
    if (finished) return
    finished = true
    handlers.onDone?.()
  }

  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      // SSE 以空行分帧；末帧可能被 TCP 分包截断 → 留在 buffer 下轮拼接
      const frames = buffer.split('\n\n')
      buffer = frames.pop() ?? ''
      for (const frame of frames) {
        let event = 'message'
        const dataLines: string[] = []
        for (const line of frame.split('\n')) {
          if (line.startsWith('event:')) event = line.slice(6).trim()
          else if (line.startsWith('data:')) dataLines.push(line.slice(5).trim())
        }
        const data = dataLines.join('\n')
        if (!data) continue

        if (event === 'error') {
          finished = true
          handlers.onError?.(String(safeParse(data).message ?? 'AI 服务异常，请稍后重试'))
          return
        }
        if (data === '[DONE]') {
          finish()
          return
        }
        const payload = safeParse(data)
        if (typeof payload.provider === 'string') handlers.onProvider?.(payload.provider)
        if (typeof payload.delta === 'string') handlers.onDelta?.(payload.delta)
      }
    }
  } catch (e) {
    // 流读取中断（abort 或网络断开）
    if ((e as Error)?.name === 'AbortError') return
    finished = true
    handlers.onError?.('模型连接中断，请重新生成')
    return
  } finally {
    // 主动释放底层连接（未读完就 abort 的场景）
    if (!finished) reader.cancel().catch(() => undefined)
  }

  // 连接先于 [DONE] 结束：视作正常收尾（finish 幂等，不会重复回调）
  finish()
}

/** 供管理端"系统设置"页热切换使用（批次五） */
export type AiMode = 'AUTO' | 'FREE_FIRST' | 'DEEPSEEK' | 'MIMO' | 'SENSENOVA' | 'MOCK'
