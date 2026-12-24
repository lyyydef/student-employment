<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRouter } from 'vue-router'
import { talentApi, type Talent } from '@/api/hiring'
import { formatDate } from '@/utils/format'
import ListPagination from '@/components/ListPagination.vue'
import SharedResume from '@/components/SharedResume.vue'
import type { ResumeVersion } from '@/api/resume'

const router = useRouter()
const query = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)
const list = ref<Talent[]>([])
const loading = ref(false)
const editing = ref<Talent | null>(null)
const snapshot = ref<ResumeVersion | null>(null)
const previewing = ref(false)
const busy = ref(false)
let revision = 0

async function load() {
  const current = ++revision
  loading.value = true
  try {
    const res = await talentApi.list(page.value, size.value, query.value.trim())
    if (current !== revision) return
    if (page.value > 1 && !res.list.length) {
      page.value = 1
      return await load()
    }
    list.value = res.list
    total.value = res.total
  } catch {
    if (current === revision) list.value = []
  } finally { if (current === revision) loading.value = false }
}

async function save() {
  if (!editing.value || busy.value) return
  busy.value = true
  try {
    const { studentId, tags, note } = editing.value
    await talentApi.edit(studentId, tags, note)
    editing.value = null
    ElMessage.success('人才资料已更新')
    await load()
  } catch { /* 保留编辑内容 */ }
  finally { busy.value = false }
}

async function remove(row: Talent) {
  try {
    await ElMessageBox.confirm('将从本企业人才库中移除该学生及内部备注，投递记录和聊天记录会保留。','移出人才库')
    busy.value = true
    await talentApi.remove(row.studentId)
    await load()
  } catch { /* 取消或请求失败 */ }
  finally { busy.value = false }
}
async function preview(row: Talent) {
  if (previewing.value) return
  previewing.value = true
  try {
    const data = await talentApi.snapshot(row.applicationId)
    if (data.version) snapshot.value = data.version
    else ElMessage.info('这份历史投递没有保存简历快照')
  } catch { /* 请求层提示 */ }
  finally { previewing.value = false }
}

function chat(row: Talent, invite = false) {
  void router.push({path:'/enterprise/chat',query:{ applicationId:row.applicationId,invite:invite?'1':undefined }})
}
onMounted(load)
</script>

<template>
  <section>
    <header>
      <h2>人才库 <small>共 {{ total }} 人</small></h2>
      <form @submit.prevent="page = 1; load()">
        <el-input v-model="query" clearable placeholder="姓名、专业、职位、标签或备注" @clear="page = 1; load()" />
        <el-button type="primary" native-type="submit">搜索</el-button>
      </form>
    </header>
    <div v-loading="loading" class="talents">
      <article v-for="row in list" :key="row.studentId">
        <h3>{{ row.name || '未填写姓名' }} <small>{{ row.major }}</small></h3>
        <p>来源职位 · {{ row.jobTitle }}
          <el-button link type="primary" :disabled="previewing" @click="preview(row)">查看投递简历</el-button>
        </p>
        <div class="tags">
          <el-tag v-for="tag in new Set(row.tags.split(/[,，、]/).map(s => s.trim()).filter(Boolean))" :key="tag" size="small">{{ tag }}</el-tag>
        </div>
        <p v-if="row.note" class="notes">{{ row.note }}</p>
        <small>更新于 {{ formatDate(row.updatedAt,true) }}</small>
        <div class="buttons">
          <el-button size="small" type="primary" @click="chat(row,true)">邀请投递</el-button>
          <el-button size="small" @click="chat(row)">发消息</el-button>
          <el-button size="small" @click="editing = {...row}">标签与备注</el-button>
          <el-button link size="small" type="danger" :disabled="busy" @click="remove(row)">移出</el-button>
        </div>
      </article>
    </div>
    <el-empty v-if="!loading && !list.length" :description="query ? '暂无匹配的人才' : '在候选人管理中选择「加入人才库」'">
      <el-button @click="router.push('/enterprise/candidates')">候选人管理</el-button>
    </el-empty>
    <ListPagination v-if="total" :total="total" :current-page="page" :page-size="size" :disabled="loading"
                    @size-change="size = $event; page = 1; load()" @current-change="page = $event; load()" />
    <el-dialog :model-value="!!snapshot" title="投递简历快照" width="min(620px,94%)" append-to-body @close="snapshot = null">
      <SharedResume v-if="snapshot" :version="snapshot" />
    </el-dialog>
    <el-dialog :model-value="!!editing" title="标签与内部备注" width="min(460px,94%)" append-to-body @close="editing = null">
      <el-form v-if="editing" label-position="top" :disabled="busy">
        <el-form-item label="标签"><el-input v-model="editing.tags" maxlength="100" placeholder="多个标签用逗号分隔" /></el-form-item>
        <el-form-item label="备注（仅本企业可见）"><el-input v-model="editing.note" type="textarea" :rows="4" maxlength="600" show-word-limit /></el-form-item>
      </el-form>
      <template #footer><el-button type="primary" :loading="busy" @click="save">保存备注</el-button></template>
    </el-dialog>
  </section>
</template>

<style scoped lang="scss">
header, form, .buttons, .tags { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
header { justify-content: space-between; margin-bottom: 18px; }
form { width: min(100%,370px); flex-wrap: nowrap; }
.talents { display: grid; grid-template-columns: repeat(auto-fill,minmax(min(100%,330px),1fr)); gap: 15px; margin-bottom: 20px; }
article { @include card-pad(18px); line-height: 1.8; overflow-wrap: anywhere; }
small, p { color: $text-muted; font-weight: 400; }
small { font-size: 12px; }
.notes { padding: 10px; background: $bg-page; margin-block: 8px; white-space: pre-wrap; }
.buttons { margin-top: 12px; .el-button { margin: 0; } }
</style>
