/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './assets/styles/index.scss'
import './assets/styles/career.css'

/**
 * Vant 函数式 API（showToast / showConfirmDialog）的样式需手动引入
 *
 * 🎤 答辩可讲：Vant 4 的**模板组件**（van-button 等）样式由
 *    `VantResolver` 在 unplugin 管道里按需注入；但
 *    `showToast()` / `showConfirmDialog()` 这类**函数式调用**不经过模板编译，
 *    解析器看不到它们，所以必须手动 import 它们的样式，
 *    否则弹出来的是无样式的裸文字（这是 Vant 4 的官方约定，很容易踩）。
 */
import { showToast } from 'vant'
import 'vant/es/toast/style'
import 'vant/es/dialog/style'
// ElMessageBox 是函数式调用，模板按需加载看不到，不引样式就会贴在左上角
import 'element-plus/es/components/message-box/style/css'
// 函数式组件还需要基础样式（overlay / popup 等被 dialog 复用）
import 'vant/es/overlay/style'
import 'vant/es/popup/style'

const app = createApp(App)

app.use(createPinia())
app.use(router)

/**
 * 全局兜底：把未捕获的渲染错误与 Promise 异常收敛到控制台，
 * 避免白屏后无任何线索（答辩现场排查用）。
 */
app.config.errorHandler = (err, _instance, info) => {
  console.error('[全局异常]', info, err)
  const path = window.location.pathname
  if (path.startsWith('/m')) {
    showToast({ message: '页面出现异常，请刷新后重试', type: 'fail' })
    return
  }
  import('element-plus').then(({ ElMessage }) => {
    ElMessage.error('页面出现异常，请刷新后重试')
  })
}

app.mount('#app')
