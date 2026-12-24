/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
export type LoginMethod = 'password' | 'sms'

export const mainlandPhonePattern = '(?:\\+86)?1[3-9][0-9]{9}'
export const mainlandPhone = new RegExp('^' + mainlandPhonePattern + '$')
