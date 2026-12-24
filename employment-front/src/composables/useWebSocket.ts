/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * WebSocket 通知通道（API文档 §12）
 *
 * 🎤 答辩可讲：
 * 1.【WS 只做"敲门"】通知本体已落库（notification 表），WS 推送丢失不丢数据。
 *    后端 NotificationService.pushUnread 会把**真实未读数**放进推送帧，
 *    但红点的唯一可信来源仍是 GET /notifications/unread-count——
 *    收到推送后回拉一次校准，逻辑层无需信任任何推送负载。
 *    ——"可靠数据以 REST 为准，WS 只做实时提醒"是实时通知的通用架构。
 * 2.【指数退避重连】1s → 2s → 4s → 8s，封顶 5 次：服务端重启时若全站客户端
 *    同时以原始间隔重连会造成连接风暴，指数退避天然错峰。
 * 3.【Token 走 URL 参数】浏览器 WS API 不支持自定义 Header（API文档 §12.1），
 *    后端 JwtHandshakeInterceptor 从 query 里取 token 鉴权——业界通行妥协。
 * 4.【刷新 token 后无缝续接】accessToken 轮换后调用 connectWs(新token)，
 *    内部先关闭旧连接再以新 token 重连，红点不会断流。
 */
type NotificationHandler = (payload: WsNotification) => void

/** 后端推送帧：{ type: "NOTIFICATION", content: string, unreadCount: number } */
export interface WsNotification {
  type: string
  content: string
  /** 后端实测传的是真实未读数（并非 API文档 说的恒为 0） */
  unreadCount: number
}

const MAX_RETRY = 5
const HEARTBEAT_MS = 30_000

let ws: WebSocket | null = null
let retry = 0
let reconnectTimer: ReturnType<typeof setTimeout> | null = null
let heartbeatTimer: ReturnType<typeof setInterval> | null = null
let currentToken = ''
/** 用户/系统主动关闭标记：阻止 onclose 触发的自动重连 */
let manualClose = false

const handlers = new Set<NotificationHandler>()

/** 1s / 2s / 4s / 8s（封顶 8s） */
const backoff = (n: number) => Math.min(1000 * 2 ** n, 8000)

function clearTimers() {
  if (reconnectTimer) {
    clearTimeout(reconnectTimer)
    reconnectTimer = null
  }
  if (heartbeatTimer) {
    clearInterval(heartbeatTimer)
    heartbeatTimer = null
  }
}

function buildUrl(token: string): string {
  // 相对路径 /ws 走 vite 代理（ws: true），生产由 nginx 转发，与 API 同源策略一致
  const proto = location.protocol === 'https:' ? 'wss' : 'ws'
  return `${proto}://${location.host}/ws/notification?token=${encodeURIComponent(token)}`
}

function connect(): void {
  if (manualClose || !currentToken) return
  if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING)) return

  try {
    ws = new WebSocket(buildUrl(currentToken))
  } catch {
    scheduleReconnect()
    return
  }

  ws.onopen = () => {
    retry = 0 // 连接成功即重置退避计数
    // 服务端 ws 无 ping 帧，应用层心跳保持连接活跃（30s，方案 §五.4 要求）
    heartbeatTimer = setInterval(() => {
      if (ws?.readyState === WebSocket.OPEN) ws.send('ping')
    }, HEARTBEAT_MS)
  }

  ws.onmessage = (evt) => {
    const raw = evt.data as string
    if (!raw || raw === 'pong') return // 忽略心跳回帧
    try {
      const msg = JSON.parse(raw) as WsNotification
      if (msg.type === 'NOTIFICATION') handlers.forEach((cb) => cb(msg))
    } catch {
      /* 忽略非 JSON 帧（如纯文本心跳） */
    }
  }

  ws.onerror = () => {
    /* onerror 之后必然触发 onclose，重连逻辑统一放 onclose，避免双触发 */
  }

  ws.onclose = () => {
    clearTimers()
    ws = null
    scheduleReconnect()
  }
}

function scheduleReconnect() {
  if (manualClose) return
  if (retry >= MAX_RETRY) return // 5 次后放弃；下次路由切换或登录时重新拉起
  const delay = backoff(retry)
  retry += 1
  reconnectTimer = setTimeout(connect, delay)
}

/** 登录成功后调用；token 更新（刷新轮换）后可重复调用无缝续接 */
export function connectWs(token: string): void {
  if (!token) return
  if (token === currentToken && ws && ws.readyState === WebSocket.OPEN) return
  currentToken = token
  retry = 0
  manualClose = false
  clearTimers()
  // 旧连接（可能是旧 token）先关掉再连
  if (ws) {
    ws.onclose = null
    ws.close()
    ws = null
  }
  connect()
}

/** 登出或页面卸载时调用：断开且不再自动重连 */
export function closeWs(): void {
  manualClose = true
  retry = 0
  clearTimers()
  if (ws) {
    ws.onclose = null
    ws.close()
    ws = null
  }
}

/** 当前连接状态（设置页/调试面板可用于展示） */
export function wsState(): 'open' | 'connecting' | 'closed' {
  if (!ws) return 'closed'
  if (ws.readyState === WebSocket.OPEN) return 'open'
  if (ws.readyState === WebSocket.CONNECTING) return 'connecting'
  return 'closed'
}

/** 注册通知回调，返回取消函数 */
export function onWsNotification(cb: NotificationHandler): () => void {
  handlers.add(cb)
  return () => {
    handlers.delete(cb)
  }
}
