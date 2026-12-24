<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
const slots = defineModel<string[]>({ required: true })
</script>
<template>
  <el-form-item label="备选时间">
    <div class="option-list">
      <div v-for="(_, index) in slots" :key="index" class="option">
        <el-date-picker v-model="slots[index]" type="datetime" placeholder="可预约时间"
                        value-format="YYYY-MM-DD HH:mm:ss" :disabled-date="(date: Date) => date.getTime() < Date.now() - 86400000" />
        <el-button link type="danger" @click="slots.splice(index,1)">移除</el-button>
      </div>
      <el-button v-if="slots.length < 4" link type="primary" @click="slots.push('')">＋ 添加备选时间</el-button>
      <small v-if="slots.length">学生可从以上时间中选择一个确认参加。</small>
    </div>
  </el-form-item>
</template>
<style scoped>
.option-list { width: 100%; display: grid; justify-items: start; gap: 6px; }
.option { display: flex; gap: 10px; width: 100%; }
.option :deep(.el-date-editor) { min-width: 0; width: 100%; }
small { line-height: 1.6; color: var(--text-muted); }
</style>
