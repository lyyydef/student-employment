/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 统一请求层（批次一核心）
 *
 * 🎤 答辩可讲（高频考点，建议主动展示这段代码）：
 * 1.【并发 401 刷新队列】token 过期瞬间往往有十几个请求同时返回 401
 *   （看板页并发拉 5 个统计接口 + 通知 + 用户信息…）。若各自为政会触发
 *   十几次 /auth/refresh——而后端每次刷新会「轮换」refreshToken（AuthService.refresh
 *   返回全新的一对 token），旧 refreshToken 仍然有效但会造成无谓的并发写，
 *   且一旦后端将来改为"刷新即作废旧 refreshToken"，第二个刷新请求起全部
 *   失败 → 用户被误踢回登录页。
 *   本层用「单飞（single-flight）+ 排队重放」解决：只有第一个 401 真正发起
 *   刷新，其余请求挂起排队；刷新成功后**各自携带自己原来的 config** 统一重放，
 *   全程仅刷新一次。
 * 2.【双 token 成对更新】refresh 返回新 accessToken + 新 refreshToken，
 *   必须成对保存，漏存 refreshToken 下轮刷新必挂。
 * 3.【防循环死锁】/auth/login、/auth/register、/auth/refresh 自身的 401
 *   不进入队列——登录 401 = 密码错误（提示而非踢出），刷新 401 = refreshToken
 *   也过期（唯一正确动作：清凭证跳登录）。
 *
 * ⚠️ 实测驱动的契约修正（相对开发文档，详见 API文档 与后端代码的差异）：
 * 4.【业务码以 HTTP 400 返回】后端 GlobalExceptionHandler.mapHttpStatus()
 *   把 1001/1002/1003/1004 全部映射为 HTTP 400。若照文档写法先取
 *   `response.status`（400）再查映射表，用户只会看到"请求参数有误"，
 *   永远看不到"今日投递已达上限"。**必须优先采用响应体里的 data.code。**
 * 5.【后端 message 优先】业务码 1001~1004 用本地策展话术（稳定、有温度），
 *   其余（400/403/404…）透出后端 message —— 后端对"请先创建简历再投递"
 *   这类场景给了具体指引，比通用文案更有用。
 */
import axios, {
  AxiosError,
  type AxiosRequestConfig,
  type AxiosResponse,
  type InternalAxiosRequestConfig,
} from 'axios'
import { ElMessage } from 'element-plus'
import 'element-plus/es/components/message/style/css' // 函数式调用需手动引样式
import { showToast } from 'vant'
import 'vant/es/toast/style'
import type { ApiResponse, LoginVO } from '@/types/api'
import { ResultCode } from '@/types/api'
import { STORAGE_KEYS } from '@/constants'
import { isMobile } from '@/utils/device'

/** 后端真实前缀（SecurityConfig 与 API文档 §1 均为 /api/v1） */
export const API_BASE = import.meta.env.VITE_API_BASE || '/api/v1'

const service = axios.create({ baseURL: API_BASE, timeout: 15000 })

/** 过期登出只允许执行一次，挡住并发 401 各自弹窗、各自跳转 */
let loggingOut = false

/* ─────────── 扩展请求配置（静默模式 / 已重试标记） ─────────── */
declare module 'axios' {
  export interface AxiosRequestConfig {
    /** 静默请求：失败不弹全局提示（红点轮询、后台刷新等非关键路径） */
    silent?: boolean
  }
}

/* ─────────── Token 存取（localStorage，文档 §13.2 推荐方案） ─────────── */
export const tokenBox = {
  get access(): string | null {
    return localStorage.getItem(STORAGE_KEYS.ACCESS)
  },
  get refresh(): string | null {
    return localStorage.getItem(STORAGE_KEYS.REFRESH)
  },
  save(access: string, refresh: string) {
    localStorage.setItem(STORAGE_KEYS.ACCESS, access)
    localStorage.setItem(STORAGE_KEYS.REFRESH, refresh)
    loggingOut = false
  },
  clear() {
    localStorage.removeItem(STORAGE_KEYS.ACCESS)
    localStorage.removeItem(STORAGE_KEYS.REFRESH)
    localStorage.removeItem(STORAGE_KEYS.USER)
  },
}

/* ─────────── 业务错误码 → 友好文案映射（文档 §1.3） ───────────
   🎤 答辩可讲：后端用业务错误码表达"规则性拒绝"（如每日投递限额），
   前端将冷冰冰的 1001 翻译成有温度的用户话术，错误码集中在一张表，
   新增规则只加一行映射，不改任何页面代码。——这正是"映射表优于 if-else
   散落"的开闭原则 */
const BIZ_MSG: Record<number, string> = {
  400: '请求参数有误',
  403: '当前账号没有权限执行此操作',
  404: '资源不存在或已被删除',
  405: '请求方法不被允许',
  409: '操作冲突（可能已被并发修改），请刷新后重试',
  429: '操作过于频繁，请稍后再试',
  500: '服务器开小差了，请稍后再试',
  1001: '今日投递已达上限（10 个/天），明天再来吧',
  1002: '撤回后需 7 天冷却期，该职位暂不可投递',
  1003: '面试邀约已超时（超过 3 天未确认）',
  1004: '当前状态不允许执行此操作',
  1005: 'Offer 已超时（超过 3 天未确认）',
}

/** 采用本地策展话术的业务码（其余优先透出后端 message） */
const CURATED_CODES = new Set<number>([
  ResultCode.DAILY_LIMIT_EXCEEDED,
  ResultCode.COOLDOWN_NOT_EXPIRED,
  ResultCode.INTERVIEW_TIMEOUT,
  ResultCode.ILLEGAL_STATE,
  ResultCode.OFFER_TIMEOUT,
])
/** 业务错误对象：页面层 catch 后可读 code 做分支（如 1002 展示冷却倒计时） */
export class BizError extends Error {
  constructor(
    public code: number,
    message: string,
  ) {
    super(message)
    this.name = 'BizError'
  }
}

/**
 * 🎤 提示通道按设备适配（批次六补丁）
 *
 * 同一份错误码映射表（BIZ_MSG）与同一条 401 刷新队列，
 * 在 PC 上弹 Element Plus Message、在 H5 上弹 Vant Toast——
 * **收敛在请求层一处**，业务页面零改动就得到移动端统一的观感。
 *
 * Vant 4 的 showToast 用 `type: 'fail'` 表达错误态（不是 EP 的 'error'），
 * 这个差异也一并在这里抹平，页面永远不用关心自己在哪个端。
 */
function toastErr(msg: string) {
  if (isMobile()) {
    showToast({ message: msg, type: 'fail', duration: 2600 })
  } else {
    ElMessage.error(msg)
  }
}

/** 解析响应体里的 { code, message }；非该结构返回 null */
function readEnvelope(payload: unknown): { code: number; message: string } | null {
  if (!payload || typeof payload !== 'object') return null
  const { code, message } = payload as Partial<ApiResponse>
  if (typeof code !== 'number') return null
  return { code, message: typeof message === 'string' ? message : '' }
}

/**
 * 两级文案策略
 *
 * 🎤 答辩可讲：为什么不全用后端 message，也不全用本地文案？
 *  · 业务规则码（1001~1004）——用**本地策展话术**：这类拒绝是"规则告知"，
 *    文案要稳定、有温度、可带引导（"明天再来吧"），不能随后端改字而漂移；
 *  · 其余（400/403/404…）——**优先透出后端 message**：后端对
 *    "请先创建简历再投递""企业注册必须填写企业名称"这类场景给了具体指引，
 *    比"请求参数有误"有用得多。
 * 一条 if 判断收敛了两种取向，页面层无需关心。
 */
function resolveMessage(code: number, backendMessage?: string): string {
  if (CURATED_CODES.has(code)) return BIZ_MSG[code]!
  if (backendMessage && backendMessage !== 'success') return backendMessage
  return BIZ_MSG[code] ?? backendMessage ?? '操作失败'
}

function fail(code: number, backendMessage?: string, silent?: boolean): Promise<never> {
  const msg = resolveMessage(code, backendMessage)
  if (!silent) toastErr(msg)
  return Promise.reject(new BizError(code, msg))
}

/* ─────────── 请求拦截：注入 Bearer ─────────── */
service.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = tokenBox.access
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

/* ─────────── 401 刷新队列 ─────────── */
interface QueueItem {
  config: InternalAxiosRequestConfig
  resolve: (value: unknown) => void
  reject: (reason: unknown) => void
}

let refreshing = false
let queue: QueueItem[] = []

/** 鉴权类接口自身的 401 不进入刷新流程（防循环） */
const isAuthUrl = (url = '') =>
  url.includes('/auth/refresh') || url.includes('/auth/login') || url.includes('/auth/register')

/**
 * 用裸 axios 调刷新接口：不经过本实例拦截器，避免 401 → 刷新 → 401 递归。
 * 注意 baseURL 与主实例保持一致，否则代理前缀会丢。
 */
async function refreshOnce(): Promise<{ accessToken: string; refreshToken: string }> {
  const { data } = await axios.post<ApiResponse<LoginVO>>(
    `${API_BASE}/auth/refresh`,
    { refreshToken: tokenBox.refresh },
    { timeout: 15000 },
  )
  if (data.code !== ResultCode.SUCCESS || !data.data) {
    throw new BizError(data.code, data.message || '登录已过期')
  }
  return data.data
}

/**
 * 强制登出：清凭证 + 带 redirect 回跳登录页。
 * 🎤 router 用动态 import 延迟引入——静态 import 会形成
 *    router → guards → stores/user → (无) 与 request → router 的潜在循环，
 *    动态引入让依赖图保持单向。
 */
async function forceLogout(message = '登录已过期，请重新登录') {
  if (loggingOut) return
  loggingOut = true
  tokenBox.clear()
  const { useUserStore } = await import('@/stores/user')
  useUserStore().clearAuth()
  const { closeWs } = await import('@/composables/useWebSocket')
  closeWs()
  const { default: router } = await import('@/router')
  const current = router.currentRoute.value
  if (current.meta.public || current.matched.length === 0) return
  toastErr(message)
  const mobile = current.path.startsWith('/m')
  await router.replace({
    path: mobile ? '/m/login' : '/login',
    query: { redirect: current.fullPath },
  })
}

/** 用新 token 重放单个请求（每个请求重放自己的 config，不共享元祖配置） */
function replay(item: QueueItem, accessToken: string) {
  const cfg = item.config
  cfg.headers.set('Authorization', `Bearer ${accessToken}`)
  service(cfg as AxiosRequestConfig).then(item.resolve, item.reject)
}

async function handle401(error: AxiosError<ApiResponse>): Promise<unknown> {
  const origin = error.config as InternalAxiosRequestConfig | undefined
  const silent = origin?.silent

  // 防循环：鉴权接口自身的 401
  if (isAuthUrl(origin?.url)) {
    const backendMsg = error.response?.data?.message
    if (origin?.url?.includes('/auth/login') || origin?.url?.includes('/auth/register')) {
      // 登录/注册 401 = 凭证错误：只提示，不弹"登录过期"也不跳转
      return fail(ResultCode.UNAUTHORIZED, backendMsg || '用户名或密码错误', silent)
    }
    await forceLogout()
    return Promise.reject(new BizError(ResultCode.UNAUTHORIZED, '登录已过期，请重新登录'))
  }

  // 无 refreshToken：无从续期。已在登出时不再重复提示。
  if (!tokenBox.refresh || loggingOut) {
    if (!loggingOut) await forceLogout('请先登录')
    return Promise.reject(new BizError(ResultCode.UNAUTHORIZED, '请先登录'))
  }

  // 刷新请求已在途 → 当前请求排队（🎤 并发去重的关键）
  if (refreshing) {
    return new Promise((resolve, reject) => {
      if (origin) queue.push({ config: origin, resolve, reject })
      else reject(new BizError(ResultCode.UNAUTHORIZED, '登录已过期'))
    })
  }

  refreshing = true
  try {
    const pair = await refreshOnce()
    tokenBox.save(pair.accessToken, pair.refreshToken) // 🎤 双 token 成对轮换
    void import('@/composables/useWebSocket').then(({ connectWs }) => {
      if (!loggingOut && tokenBox.access === pair.accessToken) connectWs(pair.accessToken)
    })
    // 🎤 重放队列：排队的 401 请求各自携带新 token 重发
    const pending = queue
    queue = []
    const token = pair.accessToken
    pending.forEach((item) => replay(item, token))
    // 触发本次刷新的"元祖"请求也要重放
    if (origin) {
      origin.headers.set('Authorization', `Bearer ${token}`)
      return service(origin as AxiosRequestConfig)
    }
    return Promise.reject(new BizError(ResultCode.UNAUTHORIZED, '登录已过期'))
  } catch (e) {
    // 刷新失败：先登出，再拒绝排队请求，避免它们各自再弹一次
    const pending = queue
    queue = []
    await forceLogout()
    pending.forEach((item) => item.reject(e))
    return Promise.reject(e)
  } finally {
    refreshing = false
  }
}

/* ─────────── 响应拦截 ───────────
   🎤 类型说明：拆包后拦截器返回的是"业务 data"而非 AxiosResponse，
   axios 的类型签名不允许这种"跨层脱壳"，因此在 use() 上做一次
   受控断言：对外暴露的 http.get<T> 通过 service.get<unknown, T>
   的第二泛型把返回值重新标注为 T，调用方拿到的类型是准确的。 */
type Fulfilled = Parameters<typeof service.interceptors.response.use>[0]
type Rejected = Parameters<typeof service.interceptors.response.use>[1]

const onFulfilled = ((response: AxiosResponse<ApiResponse>) => {
  const res = response.data
  // 二进制流（文件下载）等非信封结构直接放行
  if (!res || typeof res !== 'object' || typeof res.code !== 'number') {
    return response.data
  }
  if (res.code === ResultCode.SUCCESS) return res.data
  // 业务规则性拒绝：后端以 HTTP 200 + code 表达（部分场景）
  return fail(res.code, res.message, (response.config as AxiosRequestConfig).silent)
}) as unknown as Fulfilled

const onRejected = (async (error: AxiosError<ApiResponse>) => {
  const { response, config } = error
  const silent = (config as AxiosRequestConfig | undefined)?.silent

  if (response?.status === ResultCode.UNAUTHORIZED && config) {
    return handle401(error)
  }

  // ⚠️ 契约修正：优先采用响应体里的业务 code（1001~1004 会被后端
  //    映射成 HTTP 400，若先取 status 就永远看不到真实业务码）
  const envelope = readEnvelope(response?.data)
  const code = envelope?.code ?? response?.status ?? -1
  if (!response) {
    // 无响应：网络中断 / 超时 / 被取消
    if (axios.isCancel(error)) return Promise.reject(error)
    const msg =
      error.code === 'ECONNABORTED' ? '请求超时，请检查网络后重试' : '网络异常，请检查后端服务是否已启动'
    if (!silent) toastErr(msg)
    return Promise.reject(new BizError(-1, msg))
  }
  return fail(code, envelope?.message, silent)
}) as unknown as Rejected

service.interceptors.response.use(onFulfilled, onRejected)

/* ─────────── 对外暴露的请求方法 ───────────
   泛型直接落在"拆包后的 data"上：service.get<unknown, T> 让
   axios 的第二泛型（返回类型）等于业务 data 类型，调用方看到的就是 T。 */
export const http = {
  get: <T>(url: string, params?: object, config?: AxiosRequestConfig) =>
    service.get<unknown, T>(url, { params, ...config }),
  post: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) =>
    service.post<unknown, T>(url, data, config),
  put: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) =>
    service.put<unknown, T>(url, data, config),
  delete: <T>(url: string, config?: AxiosRequestConfig) => service.delete<unknown, T>(url, config),
  /** 文件上传：FormData 必须让浏览器自己带 boundary，不能手写 Content-Type */
  upload: <T>(url: string, form: FormData, config?: AxiosRequestConfig) =>
    service.post<unknown, T>(url, form, config),
}

export default service
