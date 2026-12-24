/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
type MenuItem = { path: string; label: string; icon: string }

export const enterpriseMenu: MenuItem[] = [
  { path: '/enterprise/dashboard', label: '工作台', icon: 'House' },
  { path: '/enterprise/jobs', label: '职位管理', icon: 'Tickets' },
  { path: '/enterprise/events', label: '校招活动', icon: 'Calendar' },
  { path: '/enterprise/candidates', label: '候选人管理', icon: 'UserFilled' },
  { path: '/enterprise/talent', label: '人才库', icon: 'Collection' },
  { path: '/enterprise/chat', label: '招聘沟通', icon: 'ChatDotRound' },
  { path: '/enterprise/interviews', label: '面试管理', icon: 'Briefcase' },
  { path: '/enterprise/onboarding', label: '录用与入职', icon: 'DocumentChecked' },
  { path: '/enterprise/offers', label: 'Offer 管理', icon: 'Star' },
  { path: '/enterprise/notifications', label: '通知中心', icon: 'Bell' },
]

export const adminMenu: MenuItem[] = [
  { path: '/admin/dashboard', label: '数据看板', icon: 'DataAnalysis' },
  { path: '/admin/companies', label: '企业审核', icon: 'OfficeBuilding' },
  { path: '/admin/jobs', label: '职位审核', icon: 'Tickets' },
  { path: '/admin/events', label: '活动审核', icon: 'Calendar' },
  { path: '/admin/users', label: '用户管理', icon: 'User' },
  { path: '/admin/settings', label: '系统设置', icon: 'Setting' },
  { path: '/admin/notifications', label: '通知中心', icon: 'Bell' },
]

export const teacherMenu: MenuItem[] = [
  { path: '/teacher/dashboard', label: '就业工作台', icon: 'DataAnalysis' },
  { path: '/teacher/notifications', label: '通知中心', icon: 'Bell' },
]
