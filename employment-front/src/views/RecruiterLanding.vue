<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, Briefcase, Calendar, DocumentChecked, TopRight, User } from '@element-plus/icons-vue'
import { companyApi, type CompanyVO } from '@/api/company'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const user = useUserStore()
const mobile = computed(() => route.path === '/m/recruit')
const isCompany = computed(() => user.hasRole(['COMPANY']))
const company = ref<CompanyVO>()
const approved = computed(() => company.value?.auditStatus === 'APPROVED')
const login = computed(() => ({
  path: mobile.value ? '/m/login' : '/login',
  query: { redirect: mobile.value ? '/m/enterprise/dashboard' : '/enterprise/dashboard' },
}))
const register = computed(() => ({
  path: login.value.path,
  query: {
    mode: 'register',
    role: 'company',
    redirect: mobile.value ? '/m/enterprise/dashboard' : '/enterprise/dashboard',
  },
}))

const statusLabel = computed(() => {
  if (!company.value) return ''
  if (company.value.auditStatus === 'APPROVED') return '资质已通过'
  if (company.value.auditStatus === 'REJECTED') return '资质需修改'
  return company.value.licenseUrl ? '资质审核中' : '待补充营业执照'
})

watch(isCompany, async (active, _, onCleanup) => {
  const request = new AbortController()
  onCleanup(() => request.abort())
  company.value = undefined
  if (!active) return
  try {
    const profile = await companyApi.me(request.signal)
    if (!request.signal.aborted) company.value = profile
  } catch {
    // 企业工作台入口依然可用。
  }
}, { immediate: true })

const workItems = [
  { title: '发布职位', description: '创建实习或应届岗位，审核通过后进入职位大厅。', icon: Briefcase,
    path: '/enterprise/jobs/edit', action: '新建职位' },
  { title: '发布校招活动', description: '提交宣讲、线上交流或双选会，审核通过后接受学生报名。', icon: Calendar,
    path: '/enterprise/events', action: '管理活动' },
  { title: '处理学生投递', description: '查看候选人简历，安排面试并跟进 Offer。', icon: User,
    path: '/enterprise/candidates', action: '查看候选人' },
]
</script>

<template>
  <div class="career-wrap recruiting-page">
    <router-link :to="mobile ? '/m/home' : '/'" class="recruit-back">
      <ArrowLeft aria-hidden="true" /> 返回首页
    </router-link>
    <section class="recruit-hero" aria-labelledby="recruit-title">
      <div class="recruit-intro">
        <h1 id="recruit-title">企业招聘</h1>
        <p>发布面向大学生的实习和校招岗位，组织招聘活动，跟进从投递到 Offer 的进度。</p>
        <div v-if="isCompany" class="recruit-actions">
          <router-link class="recruit-primary" :to="mobile ? '/m/enterprise/dashboard' : '/enterprise/dashboard'">
            {{ approved ? '进入企业工作台' : '查看企业资质' }} <TopRight aria-hidden="true" />
          </router-link>
        </div>
        <div v-else class="recruit-actions">
          <router-link :to="user.isLoggedIn ? login : register" class="recruit-primary">
            {{ user.isLoggedIn ? '切换到企业账号' : '注册企业账号' }} <TopRight aria-hidden="true" />
          </router-link>
          <router-link v-if="!user.isLoggedIn" :to="login" class="recruit-secondary">已有企业账号，去登录</router-link>
        </div>
      </div>
      <aside class="recruit-access">
        <DocumentChecked aria-hidden="true" />
        <h2>{{ isCompany ? '企业资质' : '入驻需要什么' }}</h2>
        <template v-if="company">
          <p class="company-name">{{ company.companyName }}</p>
          <span class="qualification">{{ statusLabel }}</span>
          <p v-if="company.auditStatus === 'REJECTED' && company.rejectReason">{{ company.rejectReason }}</p>
        </template>
        <p v-else>使用企业账号填写企业名称并上传营业执照。资质通过后，即可提交职位和活动。</p>
      </aside>
    </section>

    <section class="recruit-work" aria-labelledby="recruit-work-title">
      <h2 id="recruit-work-title">{{ isCompany ? '招聘工具' : '企业可以做什么' }}</h2>
      <div class="recruit-grid">
        <article v-for="item in workItems" :key="item.path" class="recruit-card">
          <span class="recruit-icon"><component :is="item.icon" aria-hidden="true" /></span>
          <h3>{{ item.title }}</h3>
          <p>{{ item.description }}</p>
          <router-link v-if="approved" :to="mobile ? '/m' + item.path : item.path" class="recruit-link">
            {{ item.action }} <TopRight aria-hidden="true" />
          </router-link>
        </article>
      </div>
    </section>
  </div>
</template>

<style scoped>
.recruiting-page { padding-block: clamp(22px, 3vw, 44px) 70px; color: var(--career-ink); }
.recruit-back, .recruit-link, .recruit-primary { display: inline-flex; align-items: center; gap: 8px; font-weight: 750; }
.recruit-back { margin-bottom: 18px; }
.recruit-back svg, .recruit-link svg, .recruit-primary svg { width: 16px; height: 16px; flex: none; }
.recruit-hero {
  display: grid; grid-template-columns: minmax(0, 1.65fr) minmax(0, 1fr); align-items: end;
  gap: clamp(24px, 5vw, 80px); padding: clamp(28px, 6vw, 88px);
  background: var(--career-dark-gradient); border-radius: 20px; color: white;
  --career-focus: var(--career-highlight);
}
.recruit-intro h1 { margin: 0; font-size: clamp(44px, 6.6vw, 94px); letter-spacing: -.065em; line-height: 1.08; font-weight: 850; }
.recruit-intro p { max-width: 30em; margin: 18px 0 24px; font-size: clamp(16px, 1.6vw, 20px); line-height: 1.65; color: var(--career-on-night-muted); }
.recruit-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 14px; }
.recruit-primary {
  min-height: 48px; padding: 0 17px; border-radius: 9px;
  background: var(--career-highlight); color: var(--career-on-highlight);
}
.recruit-primary:hover { background: white; }
.recruit-secondary { color: var(--career-on-night-muted); font-size: 14px; }
.recruit-secondary:hover { color: white; text-decoration: underline; }
.recruit-access { padding: 22px; border: 1px solid #ffffff32; background: #ffffff0c; border-radius: 14px; overflow-wrap: anywhere; }
.recruit-access > svg { width: 29px; height: 29px; color: var(--career-highlight); }
.recruit-access h2 { margin: 10px 0 8px; font-size: 21px; font-weight: 800; }
.recruit-access p { margin: 0; color: var(--career-on-night-muted); line-height: 1.7; }
.recruit-access p.company-name { color: white; }
.qualification { display: inline-block; margin: 8px 0; color: var(--career-highlight); font-size: 14px; font-weight: 700; }
.recruit-work { margin-top: 34px; }
.recruit-work h2 { margin: 0 0 14px; font-size: 25px; font-weight: 850; }
.recruit-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 15px; }
.recruit-card { display: flex; flex-direction: column; padding: 22px; border: 1px solid var(--career-line); border-radius: 14px; background: white; }
.recruit-icon { display: grid; place-items: center; width: 41px; height: 41px; border-radius: 10px; color: var(--career-night); background: var(--career-highlight); }
.recruit-icon svg { width: 21px; height: 21px; }
.recruit-card h3 { margin: 13px 0 6px; font-size: 20px; font-weight: 800; }
.recruit-card p { flex: 1; margin: 0; line-height: 1.65; color: var(--career-muted); }
.recruit-link { margin-top: 15px; width: fit-content; }
.recruit-link:hover, .recruit-back:hover { text-decoration: underline; text-underline-offset: 4px; }
@media (max-width: 760px) {
  .recruit-hero { grid-template-columns: 1fr; align-items: start; }
  .recruit-grid { grid-template-columns: 1fr; gap: 10px; }
}
</style>
