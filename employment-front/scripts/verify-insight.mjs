/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 投递洞察的一次检查。
 * 先看数据能不能算，再看接口边界，最后把接口数字和 SQL 对上。
 * 后端需已启动；默认地址是 http://localhost:8081/api/v1。
 */
import { spawn } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const scripts = [
  'verify-insight-data.mjs',
  'check-insight-api.mjs',
  'verify-insight-numbers.mjs',
]

let failed = 0
for (const script of scripts) {
  const path = fileURLToPath(new URL(`./${script}`, import.meta.url))
  console.log(`\n──── ${script} ────`)
  const code = await new Promise((resolve) => {
    const child = spawn(process.execPath, [path], { stdio: 'inherit' })
    child.on('exit', resolve)
  })
  if (code !== 0) failed++
}

if (failed) {
  console.error(`\n❌ ${failed} 个检查未通过`)
  process.exit(1)
}
console.log('\n✅ 投递洞察检查全部通过')
