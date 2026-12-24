/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { spawnSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const frontend = fileURLToPath(new URL('../', import.meta.url))
const backend = fileURLToPath(new URL('../../university-student-employment-backend/', import.meta.url))
const windows = process.platform === 'win32'

for (const [command, args, cwd] of [
  ['npm', ['run', 'build'], frontend],
  ['mvn', ['--batch-mode', 'test'], backend],
]) {
  console.log(`\nRunning ${command} ${args.join(' ')}\n`)
  // Windows 的 npm/mvn 是批处理入口；命令及参数均为固定值，不接收外部输入。
  const result = windows
    ? spawnSync('cmd.exe', ['/d', '/s', '/c', `${command}.cmd`, ...args], { cwd, stdio: 'inherit' })
    : spawnSync(command, args, { cwd, stdio: 'inherit' })
  if (result.error) console.error(result.error.message)
  if (result.error || result.status !== 0) process.exit(result.status || 1)
}

console.log('\nFrontend build and backend tests passed.\n')
