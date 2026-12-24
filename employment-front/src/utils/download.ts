/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 🎤 鉴权下载（批次三）
 *
 * 答辩可讲：简历附件的下载走「严格鉴权」（API文档 §7.3：企业仅可下载投递到
 * 自己职位的附件，学生仅可下载自己的）——鉴权凭据是 Authorization 请求头，
 * 而 `<a href="...">` / `window.open()` 这类浏览器原生下载**无法携带请求头**，
 * 直接点链接只会拿到 401。
 *
 * 因此用 fetch 取回二进制流（带 Bearer），转成 Blob 再用一个临时 <a download>
 * 触发浏览器保存。越权访问会拿到 403，由调用方按错误码提示。
 *
 * ⚠️ 注意后端返回的是 `Content-Disposition: inline`（FileService 里写的是 inline
 *    而不是 attachment），所以文件名必须由前端自己指定——这正是本函数需要
 *    fileName 参数的原因。
 */
export async function downloadAuthed(url: string, fileName: string): Promise<void> {
  const token = localStorage.getItem('accessToken') ?? ''
  const resp = await fetch(url, {
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  })

  if (!resp.ok) {
    // 尽量透出后端的 message（403 / 404 都有统一响应体）
    let message = `下载失败（HTTP ${resp.status}）`
    try {
      const payload = (await resp.clone().json()) as { message?: string }
      if (payload?.message) message = payload.message
    } catch {
      /* 非 JSON 就保留默认文案 */
    }
    throw new Error(message)
  }

  const blob = await resp.blob()
  const objectUrl = URL.createObjectURL(blob)

  const a = document.createElement('a')
  a.href = objectUrl
  a.download = fileName || 'download'
  a.style.display = 'none'
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)

  // 释放内存：延迟回收，避免部分浏览器还没来得及读取就失效
  setTimeout(() => URL.revokeObjectURL(objectUrl), 2000)
}
