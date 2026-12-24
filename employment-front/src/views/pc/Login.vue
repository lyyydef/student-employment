<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { ArrowLeft, Lock, OfficeBuilding, School, TopRight, User } from '@element-plus/icons-vue'
import { authApi } from '@/api/auth'
import loginPhoto from '@/assets/campus-atrium.webp'
import CampusBrand from '@/components/CampusBrand.vue'
import LoginMethodPicker from '@/components/LoginMethodPicker.vue'
import PhoneLoginForm from '@/components/PhoneLoginForm.vue'
import AccountPasswordDialog from '@/components/AccountPasswordDialog.vue'
import { useUserStore } from '@/stores/user'
import { DEMO_ACCOUNTS, HOME_BY_ROLE } from '@/constants'
import { connectWs } from '@/composables/useWebSocket'
import type { LoginVO } from '@/types/api'
import type { LoginMethod } from '@/utils/phone'

/**
 * 门户登录 / 注册正式版（双栏：左品牌区 + 右表单卡）
 *
 * 🎤 答辩可讲（注册契约，API文档 §2.2 + AuthService.register 实测）：
 *   ① 仅开放 STUDENT / COMPANY 注册，ADMIN 由 data.sql 预置——前端不做管理员选项；
 *   ② **企业注册必须填企业名称**，后端 `if (companyName == null || isBlank) throw`，
 *      文档漏写了这一条，照文档做企业注册必然 400；
 *   ③ 注册成功直接返回完整 LoginVO → "注册即登录"，前端零额外请求。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

type Mode = 'login' | 'register'

const mode = ref<Mode>(route.query.mode === 'register' ? 'register' : 'login')
const loginMethod = ref<LoginMethod>('password')
const passwordDialog = ref<'request' | null>(null)
const loading = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  account: '',
  password: '',
  roleKey: (route.query.role === 'company' ? 'COMPANY' : 'STUDENT') as 'STUDENT' | 'COMPANY',
  realName: '',
  major: '',
  graduationYear: new Date().getFullYear(),
  education: '本科',
  companyName: '',
})

const isRegister = computed(() => mode.value === 'register')
const isCompanyRegister = computed(() => isRegister.value && form.roleKey === 'COMPANY')

const rules: FormRules = {
  account: [{
    trigger: 'blur',
    validator: (_rule, value: string) => {
      const account = value.trim()
      if (!account) return new Error(isRegister.value ? '请输入用户名' : '请输入用户名或手机号')
      if (isRegister.value && !/^[a-zA-Z0-9_]{3,20}$/.test(account)) {
        return new Error('用户名须为 3～20 位字母、数字或下划线')
      }
      return true
    },
  }],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 32, message: '密码长度 6~32 位', trigger: 'blur' },
  ],
  companyName: [
    { required: true, message: '请填写企业名称（注册后需通过资质审核）', trigger: 'blur' },
    { max: 100, message: '企业名称最长 100 字', trigger: 'blur' },
  ],
  realName: [
    { required: true, message: '请填写真实姓名', trigger: 'blur' },
    { max: 50, message: '姓名最长 50 字', trigger: 'blur' },
  ],
  major: [
    { required: true, message: '请填写专业，需和同学填写的完全一致', trigger: 'blur' },
    { max: 50, message: '专业最长 50 字', trigger: 'blur' },
  ],
  education: [{ required: true, message: '请选择学历', trigger: 'change' }],
}

/** 只接受站内路径，防止开放重定向 */
function safeRedirect(): string | null {
  const raw = route.query.redirect
  const target = typeof raw === 'string' ? raw : ''
  if (!target || !target.startsWith('/') || target.startsWith('//')) return null
  return target
}

function fillDemo(d: (typeof DEMO_ACCOUNTS)[number]) {
  mode.value = 'login'
  loginMethod.value = 'password'
  form.account = d.username
  form.password = d.password
  form.roleKey = d.role === 'COMPANY' ? 'COMPANY' : 'STUDENT'
}

function switchMode() {
  formRef.value?.clearValidate()
}

function completeAuth(vo: LoginVO) {
  userStore.setLogin(vo)
  connectWs(vo.accessToken)
  const displayName = vo.user.realName || vo.user.companyName || vo.user.username
  ElMessage.success(isRegister.value ? `注册成功，${displayName}` : `欢迎回来，${displayName}`)
  router.replace(safeRedirect() ?? HOME_BY_ROLE[vo.user.roleKey])
}

async function submit() {
  if (loading.value) return
  loading.value = true
  try {
    const valid = await formRef.value?.validate().catch(() => false)
    if (!valid) return

    const vo = isRegister.value
      ? await authApi.register({
          username: form.account.trim(),
          password: form.password,
          roleKey: form.roleKey,
          realName: form.roleKey === 'STUDENT' ? form.realName.trim() : undefined,
          major: form.roleKey === 'STUDENT' ? form.major.trim() : undefined,
          graduationYear: form.roleKey === 'STUDENT' ? form.graduationYear : undefined,
          education: form.roleKey === 'STUDENT' ? form.education : undefined,
          companyName: isCompanyRegister.value ? form.companyName : undefined,
        })
      : await authApi.login({ account: form.account.trim(), password: form.password })

    completeAuth(vo)
  } catch {
    /* 登录 401 = 密码错误 / 注册 400 = 参数问题 —— request 层已统一翻译并提示 */
  } finally {
    loading.value = false
  }
}

// 注册态在"学生/企业"间切换时，清掉企业名称的校验残留，避免红色提示常驻
watch(
  () => form.roleKey,
  () => {
    if (!isCompanyRegister.value) form.companyName = ''
    formRef.value?.clearValidate(['companyName'])
  },
)

onMounted(() => {
  // 已登录用户直接回工作台，避免停在登录页产生"我到底登没登"的困惑
  if (userStore.isLoggedIn && userStore.roleKey) {
    router.replace(HOME_BY_ROLE[userStore.roleKey])
  }
})
</script>

<template>
  <div class="login-page">
    <aside class="brand" aria-label="校园直聘">
      <img class="brand-photo" :src="loginPhoto" width="1086" height="1448" alt="" fetchpriority="high" />
      <CampusBrand />
      <p class="slogan">下一站，<strong>由你开启。</strong></p>
    </aside>

    <main class="form-side">
      <nav class="auth-nav" aria-label="门户导航">
        <router-link to="/"><ArrowLeft aria-hidden="true" /> 返回首页</router-link>
        <router-link to="/jobs">浏览职位 <TopRight aria-hidden="true" /></router-link>
      </nav>

      <section class="form-content" aria-labelledby="auth-title">
        <header class="card-head">
          <h1 id="auth-title">{{ isRegister ? '创建账号' : '欢迎回来。' }}</h1>
          <p>{{ isRegister ? '选择学生或企业身份，开始使用校园直聘。' : '登录后可投递职位、跟进进度或管理候选人。' }}</p>
        </header>

        <el-tabs v-model="mode" stretch class="tabs" @tab-change="switchMode">
          <el-tab-pane label="登录" name="login" />
          <el-tab-pane label="注册" name="register" />
        </el-tabs>

        <LoginMethodPicker v-if="!isRegister" v-model="loginMethod" />
        <PhoneLoginForm v-if="!isRegister && loginMethod === 'sms'" @success="completeAuth" />
        <el-form v-else ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
          <el-form-item prop="account" :label="isRegister ? '用户名' : '用户名或手机号'">
            <el-input
              v-model="form.account"
              size="large"
              :placeholder="isRegister ? '3～20 位字母、数字或下划线' : '输入用户名或已绑定的手机号'"
              :maxlength="isRegister ? 20 : 50"
              autocomplete="username"
              clearable
              :prefix-icon="User"
            />
          </el-form-item>

          <el-form-item prop="password" label="密码">
            <el-input
              v-model="form.password"
              type="password"
              size="large"
              :autocomplete="isRegister ? 'new-password' : 'current-password'"
              :placeholder="isRegister ? '设置 6～32 位密码' : '输入你的密码'"
              show-password
              :prefix-icon="Lock"
            />
          </el-form-item>

          <template v-if="isRegister">
            <el-form-item label="我的身份">
              <el-radio-group v-model="form.roleKey" class="role-group" aria-label="我的身份">
                <el-radio-button value="STUDENT"><School aria-hidden="true" /> 学生</el-radio-button>
                <el-radio-button value="COMPANY"><OfficeBuilding aria-hidden="true" /> 企业</el-radio-button>
              </el-radio-group>
            </el-form-item>

            <template v-if="form.roleKey === 'STUDENT'">
              <el-form-item prop="realName" label="姓名">
                <el-input v-model="form.realName" size="large" placeholder="输入真实姓名" clearable />
              </el-form-item>
              <el-form-item prop="major" label="专业">
                <el-input
                  v-model="form.major"
                  size="large"
                  placeholder="专业，需和同学填写的完全一致"
                  clearable
                />
              </el-form-item>
              <div class="student-extra">
                <el-form-item prop="education" label="学历">
                  <el-select v-model="form.education" size="large" placeholder="学历">
                    <el-option label="专科" value="专科" />
                    <el-option label="本科" value="本科" />
                    <el-option label="硕士" value="硕士" />
                    <el-option label="博士" value="博士" />
                  </el-select>
                </el-form-item>
                <el-form-item label="毕业年份">
                  <el-input-number v-model="form.graduationYear" size="large" :min="2000" :max="2100" />
                </el-form-item>
              </div>
            </template>

            <!-- ⚠️ 后端硬校验：企业注册缺企业名称直接 400 -->
            <el-form-item v-if="isCompanyRegister" prop="companyName" label="企业名称">
              <el-input
                v-model="form.companyName"
                size="large"
                placeholder="企业名称（必填，最长 100 字）"
                clearable
              />
            </el-form-item>

            <el-alert
              v-if="isCompanyRegister"
              type="warning"
              :closable="false"
              show-icon
              class="reg-tip"
              title="企业账号注册后需上传营业执照并通过管理员审核，方可发布职位"
            />
          </template>

          <el-button
            type="primary"
            size="large"
            class="submit"
            :loading="loading"
            native-type="submit"
          >
            {{ isRegister ? '注册并登录' : '登录' }} <TopRight class="submit-arrow" aria-hidden="true" />
          </el-button>
        </el-form>
        <el-button v-if="!isRegister" link type="primary" @click="passwordDialog = 'request'">忘记密码？</el-button>
        <AccountPasswordDialog v-model="passwordDialog" @updated="form.password = ''" />

        <div v-if="DEMO_ACCOUNTS.length" class="demo">
          <span class="demo-label">使用演示账号</span>
          <div class="chips">
            <button
              v-for="d in DEMO_ACCOUNTS"
              :key="d.username"
              type="button"
              class="chip"
              @click="fillDemo(d)"
            >
              {{ d.label }}
              <em>{{ d.username }}</em>
            </button>
          </div>
        </div>
      </section>
    </main>
  </div>
</template>

<style scoped lang="scss">
.login-page {
  display: grid;
  grid-template-columns: minmax(0, 1.18fr) minmax(390px, 1fr);
  min-height: 100vh;
  background: #fff;
}

.brand {
  position: sticky;
  top: 0;
  isolation: isolate;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  justify-content: space-between;
  height: 100vh;
  height: 100dvh;
  min-height: 440px;
  padding: clamp(28px, 4.3vw, 68px);
  overflow: hidden;
  color: #fff;
  background: var(--career-night);
  --career-focus: var(--career-highlight);

  &::after {
    position: absolute;
    z-index: -1;
    inset: 0;
    content: '';
    background: linear-gradient(180deg, #0b14258c, transparent 27%, transparent 53%, #0b1425e0);
  }
}

.brand-photo {
  position: absolute;
  z-index: -2;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: 50% 52%;
}

.slogan {
  max-width: 15ch;
  margin: 0;
  font-size: clamp(36px, 4.2vw, 72px);
  line-height: 1.14;
  font-weight: 760;
  letter-spacing: -.055em;
  text-wrap: balance;

  strong {
    color: var(--career-highlight);
    font-weight: inherit;
  }
}

.form-side {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 100vh;
  padding: 28px clamp(24px, 5vw, 80px) 34px;
}

.auth-nav {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
  font-weight: 650;

  a {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    min-height: 36px;
    color: var(--career-muted);

    &:hover { color: var(--primary); text-decoration: underline; text-underline-offset: 4px; }
  }

  svg { width: 15px; height: 15px; }
}

.form-content {
  width: min(100%, 420px);
  margin: auto;
  padding-block: 24px;
}

.card-head {
  margin-bottom: 24px;

  h1 {
    font-size: clamp(32px, 3.15vw, 46px);
    line-height: 1.14;
    letter-spacing: -.045em;
    font-weight: 760;
    color: var(--career-ink);
  }

  p {
    margin-top: 10px;
    color: var(--career-muted);
    font-size: 14px;
    line-height: 1.65;
  }
}

.tabs {
  margin-bottom: 23px;

  :deep(.el-tabs__header) { margin: 0; }
  :deep(.el-tabs__nav-wrap::after), :deep(.el-tabs__active-bar) { display: none; }

  :deep(.el-tabs__nav) {
    padding: 4px;
    border: 1px solid var(--career-line);
    border-radius: 10px;
    background: var(--career-paper);
  }

  :deep(.el-tabs__nav .el-tabs__item) {
    padding-inline: 10px;
    height: 38px;
    border-radius: 7px;
    color: var(--career-muted);
    font-weight: 650;
  }

  :deep(.el-tabs__item.is-active) {
    background: #fff;
    color: var(--primary);
    box-shadow: $shadow-sm;
  }
}

.form-content {
  :deep(.el-form-item__label) { color: var(--career-ink); font-size: 13px; font-weight: 650; }
  :deep(.el-input__wrapper) {
    min-height: 46px;
    padding-inline: 13px;
    border-radius: 9px;
    background: var(--career-paper);
  }
  :deep(.el-input__inner:-webkit-autofill) {
    -webkit-box-shadow: 0 0 0 40px var(--career-paper) inset;
    -webkit-text-fill-color: var(--career-ink);
  }
}

.student-extra {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(110px, 1fr);
  gap: 12px;

  :deep(.el-input-number), :deep(.el-select) { width: 100%; }
}

.role-group {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  width: 100%;

  :deep(.el-radio-button__inner) {
    display: flex;
    justify-content: center;
    align-items: center;
    gap: 7px;
    width: 100%;
    min-height: 42px;
    border: 1px solid var(--career-line);
    border-radius: 9px;
    box-shadow: none;
    font-weight: 650;
  }

  :deep(.el-radio-button.is-active .el-radio-button__inner) {
    border-color: var(--primary);
  }

  svg { width: 16px; height: 16px; }
}

.reg-tip { margin-bottom: 16px; }

.submit {
  width: 100%;
  min-height: 48px;
  position: relative;
  border-radius: 9px;
  font-weight: 700;
}

.submit-arrow {
  position: absolute;
  right: 16px;
  width: 18px;
  height: 18px;
  color: var(--career-highlight);
}

.demo {
  margin-top: 24px;
  padding-top: 16px;
  border-top: 1px solid var(--career-line);
}

.demo-label {
  font-size: 12px;
  color: var(--career-muted);
}

.chips {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin-top: 9px;
}

.chip {
  display: grid;
  justify-items: start;
  min-width: 0;
  gap: 2px;
  padding: 8px 10px;
  font: inherit;
  font-size: 12.5px;
  font-weight: 650;
  color: var(--primary);
  background: #fff;
  border: 1px solid var(--career-line);
  border-radius: 8px;
  cursor: pointer;

  em {
    font-style: normal;
    font-size: 11px;
    font-weight: 400;
    color: var(--career-muted);
  }

  &:hover {
    border-color: var(--primary);
    background: var(--career-paper);
  }

  &:focus-visible {
    outline: 2px solid var(--primary);
    outline-offset: 2px;
  }
}

@media (max-width: 760px) {
  .login-page { grid-template-columns: 1fr; }
  .brand { position: relative; height: 220px; min-height: 0; padding: 20px 24px; }
  .brand-photo { object-position: center 58%; }
  .slogan { font-size: 31px; }
  .form-side { min-height: auto; padding: 12px 20px 64px; }
  .form-content { padding-top: 20px; }
}
</style>
