/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { setupGuards } from './guards'

/**
 * 🎤 答辩可讲：单工程双路由——views/pc（Element Plus）与 views/mobile（Vant）
 * 共用同一套逻辑层（stores/api/composables），路由层按设备分流（guards.ts）。
 *
 * 批次一~六已全部交付，26 条路由**全部指向真实页面组件**，
 * 骨架期的占位页（views/Placeholder.vue）已随批次六一起删除。
 * 回顾：批次一先用占位页 + meta.batch 标注计划批次保证骨架可跑，
 * 后续批次只替换 component、路由结构未再大改——"骨架先行"降低返工。
 *
 * 路由表结构（与开发文档 1~6 完全对齐）：
 *   门户 /         → PortalLayout（3 页）
 *   登录 /login    → 独立页面
 *   学生 /student  → StudentLayout（7 页，职位列表/详情复用门户组件）
 *   企业 /enterprise → EnterpriseLayout（6 页）
 *   管理 /admin    → AdminLayout（5 页）
 *   H5  /m         → MobileLayout（6 页）
 */
const desktopWorkspaces: RouteRecordRaw[] = [
  /* ── 学生端 ×7（批次三正式版；职位列表/详情**复用门户组件**，角色感知单页多态 🎤）── */
  {
    path: '/student',
    component: () => import('@/layouts/StudentLayout.vue'),
    meta: { roles: ['STUDENT'] },
    children: [
      {
        path: 'dashboard',
        component: () => import('@/views/pc/student/Dashboard.vue'),
        meta: { title: '学生工作台' },
      },
      {
        path: 'jobs',
        component: () => import('@/views/pc/PortalJobs.vue'),
        meta: { title: '职位大厅' },
      },
      {
        path: 'jobs/:id',
        component: () => import('@/views/pc/JobDetail.vue'),
        meta: { title: '职位详情' },
      },
      {
        path: 'resume',
        component: () => import('@/views/pc/student/ResumeManage.vue'),
        meta: { title: '简历管理' },
      },
      {
        path: 'match',
        component: () => import('@/views/pc/student/MatchCenter.vue'),
        meta: { title: '智能匹配' },
      },
      {
        path: 'career',
        component: () => import('@/views/pc/student/Career.vue'),
        meta: { title: '求职管理' },
      },
      { path: 'agent', component: () => import('@/views/CareerAgent.vue'), meta: { title: 'AI 求职助手' } },
      { path: 'offers', component: () => import('@/views/OfferCenter.vue'), meta: { title: '录用与入职' } },
      {
        path: 'calendar',
        component: () => import('@/views/pc/student/CareerCalendar.vue'),
        meta: { title: '求职日历' },
      },
      {
        path: 'chat',
        component: () => import('@/views/HiringChat.vue'),
        meta: { title: '招聘沟通' },
      },
      {
        path: 'applications',
        component: () => import('@/views/pc/student/MyApplications.vue'),
        meta: { title: '我的投递' },
      },
      {
        path: 'insight',
        redirect: '/student/applications',
      },
      {
        path: 'notifications',
        component: () => import('@/views/pc/student/NotificationCenter.vue'),
        meta: { title: '通知中心' },
      },
      {
        path: 'events',
        component: () => import('@/views/RecruitingEvents.vue'),
        props: { mine: true },
        meta: { title: '我的活动' },
      },
    ],
  },

  /* ── 企业端 ×6（批次四正式版）── */
  {
    path: '/enterprise',
    component: () => import('@/layouts/EnterpriseLayout.vue'),
    meta: { roles: ['COMPANY'] },
    children: [
      {
        path: 'dashboard',
        component: () => import('@/views/pc/enterprise/Dashboard.vue'),
        meta: { title: '企业工作台' },
      },
      {
        path: 'jobs',
        component: () => import('@/views/pc/enterprise/JobManage.vue'),
        meta: { title: '职位管理' },
      },
      {
        path: 'jobs/edit/:id?',
        component: () => import('@/views/pc/enterprise/JobEdit.vue'),
        meta: { title: '职位编辑' },
      },
      {
        path: 'candidates',
        component: () => import('@/views/pc/enterprise/Candidates.vue'),
        meta: { title: '候选人管理' },
      },
      {
        path: 'talent',
        component: () => import('@/views/pc/enterprise/TalentPool.vue'),
        meta: { title: '人才库' },
      },
      {
        path: 'chat',
        component: () => import('@/views/HiringChat.vue'),
        meta: { title: '招聘沟通' },
      },
      {
        path: 'interviews',
        component: () => import('@/views/pc/enterprise/InterviewManage.vue'),
        meta: { title: '面试管理' },
      },
      { path: 'onboarding', component: () => import('@/views/OfferCenter.vue'), meta: { title: '录用与入职' } },
      {
        path: 'offers',
        component: () => import('@/views/pc/enterprise/OfferMonitor.vue'),
        meta: { title: 'Offer 管理' },
      },
      {
        path: 'notifications',
        component: () => import('@/views/pc/student/NotificationCenter.vue'),
        meta: { title: '通知中心' },
      },
      {
        path: 'events',
        component: () => import('@/views/RecruitingEventManage.vue'),
        meta: { title: '校招活动' },
      },
    ],
  },

  /* ── 管理端 ×5（批次五正式版；通知铃铛按角色裁剪，管理员不是通知接收方）── */
  {
    path: '/admin',
    component: () => import('@/layouts/AdminLayout.vue'),
    meta: { roles: ['ADMIN'] },
    children: [
      {
        path: 'dashboard',
        component: () => import('@/views/pc/admin/Dashboard.vue'),
        meta: { title: '数据看板' },
      },
      {
        path: 'companies',
        component: () => import('@/views/pc/admin/CompanyAudit.vue'),
        meta: { title: '企业审核' },
      },
      {
        path: 'jobs',
        component: () => import('@/views/pc/admin/JobAudit.vue'),
        meta: { title: '职位审核' },
      },
      {
        path: 'users',
        component: () => import('@/views/pc/admin/UserManage.vue'),
        meta: { title: '用户管理' },
      },
      {
        path: 'notifications',
        component: () => import('@/views/pc/student/NotificationCenter.vue'),
        meta: { title: '通知中心' },
      },
      {
        path: 'settings',
        component: () => import('@/views/pc/admin/Settings.vue'),
        meta: { title: '系统设置' },
      },
      {
        path: 'events',
        component: () => import('@/views/RecruitingEventManage.vue'),
        props: { review: true },
        meta: { title: '活动审核' },
      },
    ],
  },

  {
    path: '/teacher',
    component: () => import('@/layouts/TeacherLayout.vue'),
    redirect: '/teacher/dashboard',
    meta: { roles: ['TEACHER'] },
    children: [
      { path: 'dashboard', component: () => import('@/views/TeacherDashboard.vue'), meta: { title: '就业工作台' } },
      { path: 'notifications', component: () => import('@/views/pc/student/NotificationCenter.vue'), meta: { title: '通知中心' } },
    ],
  },
]

function mobilePage(workspace: RouteRecordRaw, desktopPath: string, path: string): RouteRecordRaw {
  const page = workspace.children?.find(record => record.path === desktopPath)
  if (!page) throw new Error("Missing desktop workspace page: " + desktopPath)
  return { ...page, path }
}

const [studentWorkspace, enterpriseWorkspace, adminWorkspace, teacherWorkspace] = desktopWorkspaces
const loadMobileWorkspace = () => import('@/layouts/MobileWorkspace.vue')

const routes: RouteRecordRaw[] = [
  ...(import.meta.env.DEV || import.meta.env.MODE === 'demo' ? [{
    path: '/demo-sms',
    name: 'demo-sms',
    component: () => import('@/views/DemoSms.vue'),
    meta: { title: '演示短信收件箱', public: true },
  }] : []),
  /* ── 门户（公开，批次二正式版：数据全部来自公开接口实时计算）── */
  {
    path: '/',
    component: () => import('@/layouts/PortalLayout.vue'),
    children: [
      {
        path: '',
        name: 'home',
        component: () => import('@/views/pc/Home.vue'),
        meta: { title: '首页', public: true },
      },
      {
        path: 'help',
        name: 'help-center',
        component: () => import('@/views/HelpCenter.vue'),
        meta: { title: '帮助中心', public: true },
      },
      {
        path: 'jobs',
        name: 'portal-jobs',
        component: () => import('@/views/pc/PortalJobs.vue'),
        meta: { title: '职位大厅', public: true },
      },
      {
        path: 'recruit',
        component: () => import('@/views/RecruiterLanding.vue'),
        meta: { title: '企业招聘', public: true },
      },
      {
        path: 'jobs/:id',
        name: 'portal-job-detail',
        component: () => import('@/views/pc/JobDetail.vue'),
        meta: { title: '职位详情', public: true },
      },
      {
        path: 'companies/:id(\\d+)',
        component: () => import('@/views/CompanyProfile.vue'),
        meta: { title: '企业主页', public: true },
      },
      {
        path: 'events',
        component: () => import('@/views/RecruitingEvents.vue'),
        meta: { title: '校招日历', public: true },
      },
      {
        path: 'events/:id(\\d+)',
        component: () => import('@/views/RecruitingEventDetail.vue'),
        meta: { title: '活动详情', public: true },
      },
    ],
  },

  /* ── 登录/注册（门户双栏正式版，批次二的 TempLogin 已删除）── */
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/pc/Login.vue'),
    meta: { title: '登录', public: true },
  },

  ...desktopWorkspaces,

  /* ── H5 ×6（Vant，批次六；逻辑层与 PC 100% 复用，零新增 api/store）── */
  {
    path: '/m',
    component: () => import('@/layouts/MobileLayout.vue'),
    children: [
      {
        path: 'help',
        name: 'm-help-center',
        component: () => import('@/views/HelpCenter.vue'),
        meta: { title: '帮助中心', public: true },
      },
      {
        path: 'companies/:id(\\d+)',
        component: () => import('@/views/CompanyProfile.vue'),
        meta: { title: '企业主页', public: true },
      },
      {
        path: 'home',
        component: () => import('@/views/mobile/Home.vue'),
        meta: { title: '首页', public: true },
      },
      {
        path: 'recruit',
        component: () => import('@/views/RecruiterLanding.vue'),
        meta: { title: '企业招聘', public: true },
      },
      {
        path: 'jobs',
        component: () => import('@/views/mobile/Jobs.vue'),
        meta: { title: '职位', public: true },
      },
      {
        path: 'jobs/:id',
        component: () => import('@/views/mobile/JobDetail.vue'),
        meta: { title: '职位详情', public: true },
      },
      {
        path: 'events',
        component: () => import('@/views/RecruitingEvents.vue'),
        meta: { title: '校招日历', public: true },
      },
      {
        path: 'events/:id(\\d+)',
        component: () => import('@/views/RecruitingEventDetail.vue'),
        meta: { title: '活动详情', public: true },
      },
      {
        path: 'my-events',
        component: () => import('@/views/RecruitingEvents.vue'),
        props: { mine: true },
        meta: { title: '我的活动', roles: ['STUDENT'] },
      },
      {
        path: 'login',
        component: () => import('@/views/mobile/Login.vue'),
        meta: { title: '登录', public: true },
      },
      {
        path: 'profile',
        component: () => import('@/views/mobile/Profile.vue'),
        // 未登录也可进（页内展示登录引导），故标 public；
        // 学生动线靠页面内部的状态分支处理，避免"点我的就被踢去登录"的割裂感
        meta: { title: '我的', public: true },
      },
      {
        path: '',
        component: loadMobileWorkspace,
        props: { role: 'STUDENT' },
        meta: { roles: ['STUDENT'], assistantInHeader: true },
        children: [
          mobilePage(studentWorkspace, 'dashboard', 'workbench'),
          mobilePage(studentWorkspace, 'resume', 'resume'),
          mobilePage(studentWorkspace, 'match', 'match'),
          mobilePage(studentWorkspace, 'career', 'career'),
          mobilePage(studentWorkspace, 'calendar', 'calendar'),
          mobilePage(studentWorkspace, 'agent', 'agent'),
          mobilePage(studentWorkspace, 'offers', 'offers'),
          mobilePage(studentWorkspace, 'chat', 'chat'),
          mobilePage(studentWorkspace, 'applications', 'applications'),
          mobilePage(studentWorkspace, 'notifications', 'notifications'),
        ],
      },
      {
        path: 'enterprise',
        component: loadMobileWorkspace,
        props: { role: 'COMPANY' },
        meta: { roles: ['COMPANY'], assistantInHeader: true },
        redirect: '/m/enterprise/dashboard',
        children: enterpriseWorkspace.children ?? [],
      },
      {
        path: 'teacher',
        component: loadMobileWorkspace,
        props: { role: 'TEACHER' },
        meta: { roles: ['TEACHER'] },
        redirect: '/m/teacher/dashboard',
        children: teacherWorkspace.children ?? [],
      },
      {
        path: 'admin',
        component: loadMobileWorkspace,
        props: { role: 'ADMIN' },
        meta: { roles: ['ADMIN'], assistantInHeader: true },
        redirect: '/m/admin/dashboard',
        children: adminWorkspace.children ?? [],
      },
      {
        path: 'insight',
        component: () => import('@/views/mobile/Insight.vue'),
        meta: { title: '投递分析', roles: ['STUDENT'] },
      },
    ],
  },

  { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('@/views/NotFound.vue'), meta: { title: '页面不存在', public: true } },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: (to, _from, savedPosition) => {
    if (savedPosition) return savedPosition
    if (to.hash) {
      const target = document.getElementById(to.hash.slice(1))
      if (target) return { el: target, top: Number.parseFloat(getComputedStyle(target).scrollMarginTop) || 0 }
    }
    return { top: 0 }
  },
})

setupGuards(router)

export default router
