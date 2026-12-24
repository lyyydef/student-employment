<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { pickDegree, pickProjectDesc, resumesApi, toResumeForm, type AttachmentVO,
  type ResumeVersion, type ResumeVersionSummary } from '@/api/resume'
import { downloadAuthed } from '@/utils/download'
import { formatDate } from '@/utils/format'

const props = defineProps<{ resumeId: number }>()
defineEmits<{ close: [] }>()

const labels: Record<string, string> = {
  CREATE: '新建简历', SAVE: '保存简历', ATTACHMENT: '上传附件', ATTACHMENT_REMOVED: '删除附件',
  APPLICATION: '提交投递', BASELINE: '首次存档',
}
const pageSize = ref(8)
const page = ref(1)
const total = ref(0)
const rows = ref<ResumeVersionSummary[]>([])
const selected = ref<ResumeVersion | null>(null)
const preview = computed(() => selected.value ? toResumeForm(selected.value.resume) : null)
const busy = ref(false)
const loadFailed = ref(false)

async function load(nextPage: number) {
  busy.value = true
  loadFailed.value = false
  try {
    const result = await resumesApi.versions(props.resumeId, nextPage, pageSize.value)
    rows.value = result.list
    total.value = result.total
    page.value = nextPage
  } catch {
    loadFailed.value = true
  } finally {
    busy.value = false
  }
}

async function view(number: number) {
  busy.value = true
  try {
    selected.value = await resumesApi.version(props.resumeId, number)
  } catch {
    // 请求层会显示错误。
  } finally {
    busy.value = false
  }
}

async function download(attachment: AttachmentVO) {
  try {
    await downloadAuthed(attachment.downloadUrl, attachment.fileName)
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

onMounted(() => load(1))
</script>

<template>
  <el-dialog
    :model-value="true"
    :title="selected ? `简历版本 ${selected.versionNo}` : '历史版本'"
    width="min(680px, 94vw)"
    @closed="$emit('close')"
  >
    <div v-loading="busy" class="version-content">
      <template v-if="selected && preview">
        <el-button link type="primary" @click="selected = null">返回版本列表</el-button>
        <h3>{{ preview.title }}</h3>
        <p>{{ labels[selected.reason] ?? selected.reason }} · {{ formatDate(selected.capturedAt, true) }}</p>
        <p v-if="preview.intention">求职意向：{{ preview.intention }}</p>
        <p v-if="preview.phone || preview.email || preview.city">{{ [preview.phone, preview.email, preview.city].filter(Boolean).join(' · ') }}</p>
        <p v-if="preview.github">{{ preview.github }}</p>
        <p v-if="preview.summary" class="version-text">{{ preview.summary }}</p>
        <template v-if="preview.education.length">
          <h4>教育经历</h4>
          <p v-for="(item, index) in preview.education" :key="index">{{ [item.school, item.major, pickDegree(item), item.startDate, item.endDate].filter(Boolean).join(' · ') }}</p>
        </template>
        <template v-if="preview.projects.length">
          <h4>项目经历</h4>
          <p v-for="(item, index) in preview.projects" :key="index" class="version-text">{{ [item.name, item.role, item.startDate, item.endDate, pickProjectDesc(item)].filter(Boolean).join(' · ') }}</p>
        </template>
        <template v-if="preview.internships.length">
          <h4>实习经历</h4>
          <p v-for="(item, index) in preview.internships" :key="index" class="version-text">{{ [item.company, item.role, item.desc].filter(Boolean).join(' · ') }}</p>
        </template>
        <p v-if="preview.skills.length">技能：{{ preview.skills.join('、') }}</p>
        <p v-if="preview.campus.length">校园经历与证书：{{ preview.campus.join('、') }}</p>
        <template v-if="selected.attachments.length">
          <h4>PDF 附件</h4>
          <div v-for="attachment in selected.attachments" :key="attachment.id">
            <el-button link type="primary" @click="download(attachment)">下载 {{ attachment.fileName }}</el-button>
          </div>
        </template>
      </template>
      <template v-else>
        <el-alert v-if="loadFailed" title="版本列表加载失败" type="error" :closable="false" />
        <el-button v-if="loadFailed" link type="primary" @click="load(page)">重试</el-button>
        <el-table :data="rows" empty-text="暂无历史版本">
          <el-table-column prop="versionNo" label="版本" width="72" />
          <el-table-column label="操作类型" min-width="105">
            <template #default="{ row }">{{ labels[row.reason] ?? row.reason }}</template>
          </el-table-column>
          <el-table-column label="记录时间" min-width="155">
            <template #default="{ row }">{{ formatDate(row.capturedAt, true) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="80">
            <template #default="{ row }"><el-button link type="primary" :disabled="busy" @click="view(row.versionNo)">查看</el-button></template>
          </el-table-column>
        </el-table>
        <ListPagination
          :current-page="page"
          :page-size="pageSize"
          :page-sizes="[8, 20, 50, 100]"
          :total="total"
          :disabled="busy"
          @current-change="load"
          @size-change="pageSize = $event; load(1)"
        />
      </template>
    </div>
  </el-dialog>
</template>

<style scoped>
.version-content {
  min-height: 120px;
  overflow-wrap: anywhere;
}
.version-text {
  white-space: pre-wrap;
}
</style>
