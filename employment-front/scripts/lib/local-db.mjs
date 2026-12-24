/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { existsSync, readFileSync } from 'node:fs'
import { parseEnv } from 'node:util'

const localConfig = new URL('../../../university-student-employment-backend/employment-server/.env.local', import.meta.url)

export function requireDbPassword() {
  const configured = process.env.DB_PASSWORD
  if (configured !== undefined) return configured

  if (existsSync(localConfig)) {
    const password = parseEnv(readFileSync(localConfig, 'utf8')).DB_PASSWORD
    if (password !== undefined) return password
  }

  throw new Error('请设置 DB_PASSWORD，或在后端 employment-server/.env.local 中填写。')
}
