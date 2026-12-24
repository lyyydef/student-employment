/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 验证营业执照上传修复：图片（JPG/PNG）应被接受，并保留原始扩展名
 *
 * 修复前：validateFile 只允许 PDF → 传图片必然 400；且落盘扩展名硬编码 .pdf，
 *        图片静态映射后会被当 PDF 处理（预览失败）。
 * 修复后：营业执照允许 pdf/jpg/jpeg/png/webp 并保留扩展名；简历附件仍只允许 PDF。
 */
const BASE = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'

let pass = 0
let fail = 0
const check = (name, ok, extra = '') => {
  ok ? pass++ : fail++
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
}

const login = async (u, p) =>
  (
    await (
      await fetch(`${BASE}/auth/login`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username: u, password: p }),
      })
    ).json()
  ).data.accessToken

/** 最小合法 PNG（1×1 透明像素） */
const PNG_BYTES = Uint8Array.from([
  0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52,
  0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x06, 0x00, 0x00, 0x00, 0x1f, 0x15, 0xc4,
  0x89, 0x00, 0x00, 0x00, 0x0a, 0x49, 0x44, 0x41, 0x54, 0x78, 0x9c, 0x63, 0x00, 0x01, 0x00, 0x00,
  0x05, 0x00, 0x01, 0x0d, 0x0a, 0x2d, 0xb4, 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4e, 0x44, 0xae,
  0x42, 0x60, 0x82,
])

/** 最小 PDF 头（内容不重要，后端只看扩展名 + MIME） */
const PDF_BYTES = new TextEncoder().encode('%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n')

const upload = async (token, path, fileName, bytes, mime) => {
  const form = new FormData()
  form.append('file', new Blob([bytes], { type: mime }), fileName)
  const res = await fetch(`${BASE}${path}`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: form,
  })
  const text = await res.text()
  let json = null
  try {
    json = JSON.parse(text)
  } catch {
    /* 非 JSON */
  }
  return { status: res.status, code: json?.code, message: json?.message, data: json?.data }
}

const comp = await login('company1', '123456')
const stu = await login('student1', '123456')

console.log('── 营业执照上传（企业）──')
const png = await upload(comp, '/files/upload-license', 'license.png', PNG_BYTES, 'image/png')
check('PNG 营业执照上传成功', png.status === 200, `${png.data?.url ?? png.message}`)
check(
  '落盘保留 .png 扩展名（修复点）',
  !!png.data?.url && png.data.url.endsWith('.png'),
  png.data?.url ?? '',
)

const jpg = await upload(comp, '/files/upload-license', 'license.jpg', PNG_BYTES, 'image/jpeg')
check('JPG 营业执照上传成功', jpg.status === 200, jpg.data?.url ?? jpg.message)
check('落盘保留 .jpg 扩展名', !!jpg.data?.url && jpg.data.url.endsWith('.jpg'), jpg.data?.url ?? '')

const pdf = await upload(comp, '/files/upload-license', 'license.pdf', PDF_BYTES, 'application/pdf')
check('PDF 营业执照仍可上传（不影响原有能力）', pdf.status === 200, pdf.data?.url ?? pdf.message)

const bad = await upload(comp, '/files/upload-license', 'hack.exe', PNG_BYTES, 'application/octet-stream')
check('非法格式被拒', bad.status !== 200, `HTTP ${bad.status} msg=${bad.message}`)

console.log('\n── 简历附件仍严格只允许 PDF（不应被本次修复放宽）──')
const resumePng = await upload(stu, '/files/upload', 'resume.png', PNG_BYTES, 'image/png')
check(
  '简历附件传 PNG 被拒',
  resumePng.status !== 200,
  `HTTP ${resumePng.status} msg=${resumePng.message}`,
)
const resumePdf = await upload(stu, '/files/upload', 'resume.pdf', PDF_BYTES, 'application/pdf')
check('简历附件传 PDF 成功', resumePdf.status === 200, resumePdf.data?.fileName ?? resumePdf.message)

console.log('\n── 上传后的 URL 可静态访问 ──')
if (png.data?.url) {
  const r = await fetch(`http://localhost:5173${png.data.url}`)
  check('营业执照 URL 可访问', r.status === 200, `HTTP ${r.status} content-type=${r.headers.get('content-type')}`)
}

console.log(`\n════ 合计 ${pass + fail} 项，通过 ${pass}，失败 ${fail} ════`)
process.exit(fail ? 1 : 0)
