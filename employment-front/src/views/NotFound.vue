<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { useRouter } from 'vue-router'

/** 未知地址：明确告诉用户走错了，而不是静默送回首页。 */
const router = useRouter()
</script>

<template>
  <main class="not-found">
    <p class="code">404</p>
    <h1>这个页面不存在</h1>
    <p>地址可能写错了，或者页面已经调整过。</p>
    <el-button type="primary" @click="router.push('/')">回到首页</el-button>
  </main>
</template>

<style scoped lang="scss">
.not-found {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 70vh;
  color: $text-secondary;
  text-align: center;
}

.code {
  margin: 0;
  font-size: 72px;
  font-weight: 700;
  line-height: 1;
  color: $primary;
}

h1 {
  margin: 8px 0;
  color: $ink;
}
</style>
