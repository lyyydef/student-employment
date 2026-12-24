/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 设备检测（PC / H5 分流判定依据）
 * 🎤 答辩可讲：单工程双路由的"路由器"就是这一个函数——
 *   ① UA 判定为主（覆盖 Android/iOS/HarmonyOS 等新系统）；
 *   ② 辅以「窄屏 + 触屏」复合条件，捕获 UA 伪装的边缘情况
 *      （例如桌面浏览器的移动模拟器会把 UA 改掉但 innerWidth 仍偏大）；
 *   ③ 支持 ?pc=1 / ?mobile=1 强制覆盖，方便答辩现场同一台电脑演示两端。
 */
const MOBILE_UA = /Android|iPhone|iPad|iPod|Mobile|HarmonyOS|Windows Phone/i

/** 强制分流覆盖（URL 查询参数，刷新后失效，不影响本地存储） */
function forced(): 'pc' | 'mobile' | null {
  try {
    const q = new URLSearchParams(window.location.search)
    if (q.get('pc') === '1') return 'pc'
    if (q.get('mobile') === '1') return 'mobile'
  } catch {
    /* SSR / 非浏览器环境忽略 */
  }
  return null
}

export function isMobile(): boolean {
  const force = forced()
  if (force) return force === 'mobile'
  if (MOBILE_UA.test(navigator.userAgent)) return true
  if (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1) return true
  return window.innerWidth < 768 && 'ontouchstart' in window
}

/** 是否触屏设备（H5 交互细节用，如是否启用长按） */
export function isTouchDevice(): boolean {
  return 'ontouchstart' in window || navigator.maxTouchPoints > 0
}
