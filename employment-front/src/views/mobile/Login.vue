<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft } from '@element-plus/icons-vue'
import { showSuccessToast, showToast } from 'vant'
import { authApi } from '@/api/auth'
import loginPhoto from '@/assets/campus-atrium.webp'
import CampusBrand from '@/components/CampusBrand.vue'
import LoginMethodPicker from '@/components/LoginMethodPicker.vue'
import PhoneLoginForm from '@/components/PhoneLoginForm.vue'
import AccountPasswordDialog from '@/components/AccountPasswordDialog.vue'
import { useUserStore } from '@/stores/user'
import { DEMO_ACCOUNTS, MOBILE_HOME_BY_ROLE } from '@/constants'
import { connectWs } from '@/composables/useWebSocket'
import type { LoginVO } from '@/types/api'
import type { LoginMethod } from '@/utils/phone'

/**
 * H5 登录 / 注册
 *
 * 🎤 答辩可讲：与 PC 的 `views/pc/Login.vue` **业务逻辑逐字同构**——
 *   同一个 `authApi.login/register`、同一张 `DEMO_ACCOUNTS`、
 *   按用户角色进入手机工作台，并校验登录后继续访问的站内地址。
 *   差异只有两处：
 *     ① 渲染从「双栏卡片」变成「Vant Field 表单」；
 *     ② 成功提示从 ElMessage 换成 showSuccessToast。
 *
 * ⚠️ 保留 PC 端的两个契约修正：
 *   ① 企业注册必须填企业名称（`AuthService.register` 硬校验，文档漏写）；
 *   ② 登录失败是 HTTP 401 + code 401，由 request 层翻译为"用户名或密码错误"。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

type Mode = 'login' | 'register'
const mode = ref<Mode>(route.query.mode === 'register' ? 'register' : 'login')
const loginMethod = ref<LoginMethod>('password')
const passwordDialog = ref<'request' | null>(null)
const loading = ref(false)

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

/** 只接受站内路径，防止开放重定向（与 PC 端同一实现） */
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

function goBack() {
  if (router.options.history.state.back) {
    router.back()
  } else {
    router.push('/m/home')
  }
}

function completeAuth(vo: LoginVO) {
  userStore.setLogin(vo)
  connectWs(vo.accessToken)
  showSuccessToast(`欢迎，${vo.user.realName || vo.user.companyName || vo.user.username}`)
  router.replace(safeRedirect() ?? MOBILE_HOME_BY_ROLE[vo.user.roleKey])
}

async function submit() {
  if (loading.value) return

  const account = form.account.trim()
  if (!account) {
    showToast(isRegister.value ? '请输入用户名' : '请输入用户名或手机号')
    return
  }
  if (isRegister.value && !/^[a-zA-Z0-9_]{3,20}$/.test(account)) {
    showToast('用户名 3~20 位字母、数字或下划线')
    return
  }
  if (!form.password) {
    showToast('请输入密码')
    return
  }
  if (form.password.length < 6 || form.password.length > 32) {
    showToast('密码长度 6~32 位')
    return
  }
  if (isRegister.value && form.roleKey === 'STUDENT') {
    if (!form.realName.trim() || !form.major.trim() || !form.education) {
      showToast('请填写姓名、专业和学历')
      return
    }
  }
  if (isCompanyRegister.value && !form.companyName.trim()) {
    // ⚠️ 后端硬校验：企业注册缺企业名称直接 400
    showToast('请填写企业名称')
    return
  }

  loading.value = true
  try {
    const vo = isRegister.value
      ? await authApi.register({
          username: account,
          password: form.password,
          roleKey: form.roleKey,
          realName: form.roleKey === 'STUDENT' ? form.realName.trim() : undefined,
          major: form.roleKey === 'STUDENT' ? form.major.trim() : undefined,
          graduationYear: form.roleKey === 'STUDENT' ? form.graduationYear : undefined,
          education: form.roleKey === 'STUDENT' ? form.education : undefined,
          companyName: isCompanyRegister.value ? form.companyName.trim() : undefined,
        })
      : await authApi.login({ account, password: form.password })

    completeAuth(vo)
  } catch {
    /* request 层已按设备弹 Vant Toast */
  } finally {
    loading.value = false
  }
}

// 切换到学生时清掉企业名称，避免残留校验提示
watch(
  () => form.roleKey,
  () => {
    if (!isCompanyRegister.value) form.companyName = ''
  },
)

onMounted(() => {
  // 已登录直接回工作台（PC 端的守则会把它分流到 /m/*，这里再兜一道）
  if (userStore.isLoggedIn && userStore.roleKey) {
    router.replace(MOBILE_HOME_BY_ROLE[userStore.roleKey])
  }
})
</script>

<template>
  <div class="m-login">
    <header class="brand">
      <img class="brand-photo" :src="loginPhoto" width="1086" height="1448" alt="" fetchpriority="high" />
      <div class="brand-nav">
        <CampusBrand compact to="/m/home" />
        <button class="back" type="button" @click="goBack"><ArrowLeft aria-hidden="true" /> 返回</button>
      </div>
      <p class="slogan">下一站，<strong>由你开启。</strong></p>
    </header>

    <main class="login-content" aria-labelledby="auth-title">
      <header class="auth-heading">
        <h1 id="auth-title">{{ isRegister ? '创建账号' : '欢迎回来。' }}</h1>
        <p>{{ isRegister ? '选择学生或企业身份，开始使用校园直聘。' : '登录后可投递职位、跟进进度或管理候选人。' }}</p>
      </header>

      <van-tabs v-model:active="mode" class="tabs">
        <van-tab title="登录" name="login" />
        <van-tab title="注册" name="register" />
      </van-tabs>

      <LoginMethodPicker v-if="!isRegister" v-model="loginMethod" />
      <PhoneLoginForm v-if="!isRegister && loginMethod === 'sms'" @success="completeAuth" />
      <van-form v-else class="form" @submit="submit">
        <van-cell-group inset>
          <van-field
            v-model="form.account"
            name="account"
            :label="isRegister ? '用户名' : '用户名或手机号'"
            :label-width="isRegister ? undefined : '7em'"
            :placeholder="isRegister ? '3～20 位字母、数字或下划线' : '输入账号'"
            :maxlength="isRegister ? 20 : 50"
            autocomplete="username"
            clearable
          />
          <van-field
            v-model="form.password"
            type="password"
            name="password"
            label="密码"
            :placeholder="isRegister ? '设置 6～32 位密码' : '输入你的密码'"
            :autocomplete="isRegister ? 'new-password' : 'current-password'"
            clearable
          />

          <template v-if="isRegister">
            <van-field name="roleKey" label="我的身份">
              <template #input>
                <van-radio-group v-model="form.roleKey" direction="horizontal">
                  <van-radio name="STUDENT">学生</van-radio>
                  <van-radio name="COMPANY">企业</van-radio>
                </van-radio-group>
              </template>
            </van-field>

            <template v-if="form.roleKey === 'STUDENT'">
              <van-field v-model="form.realName" label="姓名" placeholder="真实姓名" clearable />
              <van-field v-model="form.major" label="专业" placeholder="需和同学填写的完全一致" clearable />
              <van-field name="education" label="学历">
                <template #input>
                  <van-radio-group v-model="form.education" direction="horizontal">
                    <van-radio name="专科">专科</van-radio>
                    <van-radio name="本科">本科</van-radio>
                    <van-radio name="硕士">硕士</van-radio>
                    <van-radio name="博士">博士</van-radio>
                  </van-radio-group>
                </template>
              </van-field>
              <van-field label="毕业年份">
                <template #input>
                  <van-stepper v-model="form.graduationYear" :min="2000" :max="2100" />
                </template>
              </van-field>
            </template>

            <van-field
              v-if="isCompanyRegister"
              v-model="form.companyName"
              name="companyName"
              label="企业名称"
              placeholder="必填，注册后需资质审核"
              clearable
            />
          </template>
        </van-cell-group>

        <div v-if="isCompanyRegister" class="tip">
          企业账号注册后需上传营业执照并通过管理员审核，方可发布职位。
        </div>

        <div class="submit">
          <van-button type="primary" block native-type="submit" :loading="loading">
            {{ isRegister ? '注册并登录' : '登录' }}
          </van-button>
        </div>
      </van-form>
      <el-button v-if="!isRegister" link type="primary" @click="passwordDialog = 'request'">忘记密码？</el-button>
      <AccountPasswordDialog v-model="passwordDialog" @updated="form.password = ''" />

      <!-- 演示账号（复用 constants 的 DEMO_ACCOUNTS） -->
      <div v-if="DEMO_ACCOUNTS.length" class="demo">
        <div class="demo-label">使用演示账号</div>
        <div class="chips">
          <van-button
            v-for="d in DEMO_ACCOUNTS"
            :key="d.username"
            size="small"
            plain
            type="primary"
            class="demo-chip"
            @click="fillDemo(d)"
          >
            {{ d.label }}
          </van-button>
        </div>
      </div>
    </main>
  </div>
</template>

<style scoped lang="scss">
.m-login {
  min-height: 100vh;
  background: #fff;
}

.brand {
  position: relative;
  isolation: isolate;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  min-height: 204px;
  padding: 17px 20px 21px;
  overflow: hidden;
  color: #fff;
  background: var(--career-night);

  &::after {
    position: absolute;
    z-index: -1;
    inset: 0;
    content: '';
    background: linear-gradient(180deg, #0b1425b8, transparent 45%, #0b1425db);
  }
}

.brand-photo {
  position: absolute;
  z-index: -2;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: 50% 56%;
}

.brand-nav {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.back {
  min-height: 36px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 0 10px;
  border: 1px solid #ffffff50;
  border-radius: 8px;
  background: #0b142552;
  color: #fff;
  font: inherit;
  cursor: pointer;

  svg { width: 14px; height: 14px; }
}

.slogan {
  font-size: clamp(27px, 7vw, 36px);
  line-height: 1.2;
  font-weight: 760;
  letter-spacing: -.04em;

  strong { color: var(--career-highlight); font-weight: inherit; }
}

.login-content {
  max-width: 480px;
  margin-inline: auto;
  padding: 23px 20px 64px;
}

.auth-heading {
  margin-bottom: 18px;

  h1 {
    color: var(--career-ink);
    font-size: 30px;
    line-height: 1.2;
    letter-spacing: -.04em;
  }

  p {
    margin-top: 7px;
    color: var(--career-muted);
    font-size: 13px;
    line-height: 1.55;
  }
}

.tabs {
  margin-bottom: 17px;
  --van-tabs-line-height: 42px;

  :deep(.van-tabs__nav) {
    box-sizing: border-box;
    padding: 4px;
    border: 1px solid var(--career-line);
    border-radius: 10px;
    background: var(--career-paper);
  }

  :deep(.van-tabs__line) { display: none; }
  :deep(.van-tab) { border-radius: 7px; font-weight: 650; }

  :deep(.van-tab--active) {
    background: #fff;
    color: var(--primary);
    box-shadow: $shadow-sm;
  }
}

.form {
  :deep(.van-cell-group) {
    margin-inline: 0;
    border: 1px solid var(--career-line);
    border-radius: 10px;
  }

  :deep(.van-cell) {
    min-height: 44px;
    background: var(--career-paper);
  }

  :deep(.van-field__control:-webkit-autofill) {
    -webkit-box-shadow: 0 0 0 40px var(--career-paper) inset;
    -webkit-text-fill-color: var(--career-ink);
  }
}

.tip {
  margin-top: 12px;
  font-size: 12px;
  line-height: 1.65;
  color: $warning;
}

.submit {
  margin-top: 17px;

  :deep(.van-button) {
    border-radius: 9px;
    font-weight: 700;
  }
}

.demo {
  margin-top: 22px;
  padding-top: 14px;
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

.demo-chip {
  min-width: 0;
  height: 36px;
  border-color: var(--career-line);
  border-radius: 8px;
  font-weight: 650;
}
</style>
