<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
const reason = defineModel<string>({ required: true })
const templates = [
  '本次招聘优先考虑与岗位要求更匹配的经历。',
  '目前的技能或项目经验与岗位要求有差距。',
  '可到岗时间与本次招聘安排暂不匹配。',
  '本轮岗位名额有限，综合评估后暂未进入下一阶段。',
]
</script>

<template>
  <div class="rejection-reason">
    <div class="templates" aria-label="淘汰原因模板">
      <el-button v-for="item in templates" :key="item" size="small" plain @click="reason = item">{{ item }}</el-button>
    </div>
    <el-input v-model="reason" aria-label="学生可见的原因" type="textarea" :rows="3" maxlength="200"
              show-word-limit placeholder="选择模板后可修改，也可以直接填写原因" />
  </div>
</template>

<style scoped>
.rejection-reason { display: grid; gap: 10px; width: 100%; }
.templates { display: flex; flex-wrap: wrap; gap: 6px; }
.templates :deep(.el-button) { margin: 0; height: auto; white-space: normal; padding-block: 6px; }
</style>
