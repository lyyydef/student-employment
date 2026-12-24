<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<template>
  <div class="icon-demo">
    <h3>✅ 图标自动导入演示（真正零 import、零报错）</h3>

    <!-- ✅ 方式1：模板中直接使用 —— 完全无需 import -->
    <div class="icon-group">
      <h4>① 模板中直接用（推荐）</h4>
      <div class="icons">
        <Edit title="编辑" />
        <Delete title="删除" />
        <Search title="搜索" />
        <Plus title="添加" />
        <Close title="关闭" />
        <Warning title="警告" />
      </div>
    </div>

    <!-- ✅ 方式2：结合 Element Plus 按钮 -->
    <div class="icon-group">
      <h4>② 结合按钮组件</h4>
      <div class="icons">
          <el-button type="primary" v-for="icon in iconList" :key="icon">
            <AppIcon :name="icon" size="16"></AppIcon>
            <span>{{ icon }}</span>
          </el-button>
      </div>

      <el-button type="primary">
        <AppIcon name="edit" size="16"></AppIcon>
        <span>编辑</span>
      </el-button>
      <el-button type="danger">
        <AppIcon name="delete" size="16"></AppIcon>
        <span>删除</span>
      </el-button>
      <el-button type="success">
        <AppIcon name="search" size="16"></AppIcon>
        <span>搜索</span>
      </el-button>
    </div>

    <!-- ✅ 方式3：动态切换图标（通过 v-if 控制显示）-->
    <div class="icon-group">
      <h4>③ 动态切换图标（模板方式）</h4>
      <el-button @click="toggleIcon" type="warning">
        <template #icon>
          <Edit v-if="showEditIcon" />
          <Delete v-else />
        </template>
        切换图标 ({{ showEditIcon ? '编辑' : '删除' }})
      </el-button>
    </div>

    <!-- ✅ 方式4：在表格/列表中使用 -->
    <div class="icon-group">
      <h4>④ 实际业务场景 - 操作列</h4>
      <el-table :data="tableData" border style="width: 100%">
        <el-table-column prop="name" label="姓名" />
        <el-table-column prop="role" label="角色" />
        <el-table-column label="操作" width="200">
          <template #default>
            <el-button type="primary" size="small" icon="Edit">
编辑
            </el-button>
            <el-button type="danger" size="small" icon="Delete">
 删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { Close, Delete, Edit, Plus, Search, Warning } from '@element-plus/icons-vue'

const showEditIcon = ref(true)

const toggleIcon = () => {
  showEditIcon.value = !showEditIcon.value
}

const tableData = [
  { name: '张三', role: '学生' },
  { name: '李四', role: '管理员' },
]

const iconList = ['edit', 'delete', 'search']
</script>

<style scoped>
.icon-demo {
  padding: 20px;
}

.icon-group {
  margin-bottom: 24px;
}

.icons {
  display: flex;
  gap: 16px;
  font-size: 24px;
  color: var(--primary);
  cursor: pointer;
}

.icons:hover {
  color: #66b1ff;
}
</style>
