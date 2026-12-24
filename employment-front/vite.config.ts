/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import Icons from 'unplugin-icons/vite'
import IconsResolver from 'unplugin-icons/resolver'
import { ElementPlusResolver, VantResolver } from 'unplugin-vue-components/resolvers'
import { readFileSync } from 'node:fs'
import path from 'node:path'

// 🎤 答辩可讲：双组件库按需加载——ElementPlusResolver + VantResolver
// 挂在同一个 unplugin 管道里，模板里用到谁就编译谁的组件与样式，
// 双库共存但 tree-shaking 后增量仅约 80KB gzip。

/**
 * 📱 手机调试配置说明：
 *
 * 1. 将 MOBILE_DEBUG 设为 true 启用手机调试模式
 * 2. 将 HOST_IP 改为你电脑的局域网 IP（运行 ipconfig 查看）
 *    - 家庭 WiFi 通常是 192.168.x.x 或 10.x.x.x
 *    - 公司/学校网络可能不同
 *
 * ⚠️ 调试完成后记得改回 false，避免安全隐患
 */
const MOBILE_DEBUG = false  // 🔴 手机调试时改为 true，调试完改回 false
const HOST_IP = '127.0.0.1'  // 📍 填写你的电脑局域网 IP
const previewHeader = 'X-Campus-Local-Sms-Preview'
const previewKeyFile = path.resolve(__dirname, '../.campus-runtime/main-runtime/.env.sms-preview')
const previewEndpoints = ['/api/v1/auth/login/sms/code', '/api/v1/auth/phone/code']
const elementPlusStyles = [
  'alert', 'aside', 'badge', 'base', 'button', 'card', 'checkbox', 'col',
  'config-provider', 'container', 'date-picker', 'dialog', 'divider', 'drawer',
  'dropdown', 'dropdown-item', 'dropdown-menu', 'empty', 'form', 'form-item',
  'header', 'icon', 'image', 'input', 'input-number', 'loading', 'main', 'menu',
  'menu-item', 'option', 'pagination', 'progress', 'radio', 'radio-button',
  'radio-group', 'row', 'select', 'skeleton', 'tab-pane', 'table',
  'table-column', 'tabs', 'tag', 'tooltip', 'upload',
]
const vantStyles = [
  'badge', 'button', 'cell', 'cell-group', 'dropdown-item', 'dropdown-menu',
  'empty', 'field', 'form', 'icon', 'list', 'loading', 'nav-bar', 'picker',
  'popup', 'pull-refresh', 'radio', 'radio-group', 'stepper', 'sticky',
  'tab', 'tabbar', 'tabbar-item', 'tabs', 'tag',
]

export default defineConfig({
  plugins: [
    vue(),
    AutoImport({
      imports: ['vue', 'vue-router', 'pinia'],
      resolvers: [
        ElementPlusResolver(),
        VantResolver(),
        IconsResolver({ prefix: 'Icon' })
      ],
      dts: 'src/types/auto-imports.d.ts',
    }),
    Components({
      resolvers: [
        ElementPlusResolver(),
        VantResolver(),
        IconsResolver({ prefix: 'Icon' })
      ],
      dts: 'src/types/components.d.ts',
    }),
    Icons({
      scale: 1.2,
      defaultClass: 'inline-block',
      autoInstall: true,
    }),
  ],
  resolve: { alias: { '@': path.resolve(__dirname, 'src') } },
  optimizeDeps: {
    // 模板解析器生成的导入在开发依赖扫描中不可见，提前处理避免首次切页时重新打包。
    include: [
      'element-plus/es',
      ...elementPlusStyles.map((name) => `element-plus/es/components/${name}/style/css`),
      'vant/es',
      ...vantStyles.map((name) => `vant/es/${name}/style/index`),
    ],
  },
  css: {
    preprocessorOptions: {
      scss: {
        // 🎨 色板 Token 注入所有 SCSS 文件（variables.scss 内只有变量与 mixin，
        //    避免重复注入 :root 的经典坑）。
        //    ⚠️ 这里**只注入 variables.scss**：element-theme.scss 需要显式
        //    @use 它才能拿到 Token（Sass 的 @use 是独立作用域），若把它也放进
        //    注入列表，它会被注入到自己文件顶部形成自引用循环。
        //    它由 index.scss 显式 @use，而 theme-chalk 的 $--colors 覆盖
        //    依赖的是"变量先于 theme-chalk 定义"，index.scss 正是这个时机。
        additionalData: `@use "@/assets/styles/variables.scss" as *;\n`,
      },
    },
  },
  server: {
    port: 5173,
    fs: {
      deny: ['.env', '.env.*', '*.{crt,pem}', '**/.git/**', '**/.campus-runtime/**'],
    },
    // 🎤 默认只监听本机，按需开启局域网调试
    host: MOBILE_DEBUG ? HOST_IP : '127.0.0.1',
    // 🎤 开发期同源代理：前端只发相对路径请求，彻底绕开 CORS，
    //    且生产环境 nginx 按同样前缀转发即可，前后端配置零改动迁移
    proxy: {
      '/api': {
        target: MOBILE_DEBUG ? `http://${HOST_IP}:8080` : 'http://127.0.0.1:8080',
        changeOrigin: true,
        configure(proxy) {
          proxy.on('proxyReq', (outgoing, incoming) => {
            outgoing.removeHeader(previewHeader)
            if (incoming.method !== 'POST' ||
                !previewEndpoints.includes(incoming.url?.split('?')[0] ?? '')) return

            const remote = incoming.socket.remoteAddress ?? ''
            const host = incoming.headers.host ?? ''
            if (!['127.0.0.1', '::1', '::ffff:127.0.0.1'].includes(remote) ||
                !/^(?:localhost|127\.0\.0\.1|\[::1\])(?::[0-9]+)?$/i.test(host) ||
                incoming.headers.forwarded || incoming.headers['x-forwarded-for']) return

            try {
              const key = readFileSync(previewKeyFile, 'utf8').trim()
              if (/^[a-f0-9]{64}$/.test(key)) outgoing.setHeader(previewHeader, key)
            } catch {
              // 本地预览密钥可选，普通开发模式仍使用后端日志。
            }
          })
        },
      },
      '/uploads': {
        target: MOBILE_DEBUG ? `http://${HOST_IP}:8080` : 'http://127.0.0.1:8080',
        changeOrigin: true
      },
      '/ws': {
        target: MOBILE_DEBUG ? `ws://${HOST_IP}:8080` : 'ws://127.0.0.1:8080',
        ws: true
      },
    },
  },
})
