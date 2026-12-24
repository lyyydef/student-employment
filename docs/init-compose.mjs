// Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only
import { randomBytes } from 'node:crypto'
import { readFileSync, writeFileSync } from 'node:fs'

const dir = new URL('../university-student-employment-backend/engineering/containers/', import.meta.url)
let template = readFileSync(new URL('compose.env.example', dir), 'utf8')
for (const key of ['MYSQL_ROOT_PASSWORD', 'APP_DATABASE_PASSWORD', 'MIGRATION_DATABASE_PASSWORD', 'EMPLOYMENT_JWT_SECRET']) {
  const blank = new RegExp('^' + key + '=(?=\\r?$)', 'm')
  if (!blank.test(template)) throw new Error('请检查模板中的空白字段 ' + key)
  template = template.replace(blank, key + '=' + randomBytes(24).toString('hex'))
}
try {
  writeFileSync(new URL('compose.env.local', dir), template, { flag: 'wx', mode: 0o600 })
  console.log('已生成 containers/compose.env.local。请妥善保管，切勿提交。')
} catch (error) {
  if (error.code !== 'EEXIST') throw error
  console.error('compose.env.local 已存在，原配置未改动。可直接使用原配置继续。')
  process.exitCode = 1
}
