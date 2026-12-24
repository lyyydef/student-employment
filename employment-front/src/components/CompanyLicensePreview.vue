<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
import { Picture } from '@element-plus/icons-vue'
import { companyApi } from '@/api/company'

const props = defineProps<{ companyId: number; draft?: File | null }>()
const visible = ref(false)
const loading = ref(false)
const error = ref(false)
const source = ref('')
const pdf = ref(false)
let request: AbortController | undefined

function release() {
  request?.abort()
  request = undefined
  if (source.value) URL.revokeObjectURL(source.value)
  source.value = ''
}

function close() {
  visible.value = false
  release()
}

function draftBlob(file: File) {
  const extension = file.name.split('.').pop()?.toLowerCase()
  const type = extension === 'pdf' ? 'application/pdf'
    : extension === 'png' ? 'image/png'
    : extension === 'webp' ? 'image/webp' : 'image/jpeg'
  return new Blob([file], { type })
}

async function open() {
  release()
  visible.value = true
  loading.value = true
  error.value = false
  const pending = new AbortController()
  request = pending
  try {
    const blob = props.draft
      ? draftBlob(props.draft)
      : await companyApi.previewLicense(props.companyId, pending.signal)
    if (pending.signal.aborted) return
    if (!['application/pdf', 'image/png', 'image/jpeg', 'image/webp'].includes(blob.type)) {
      error.value = true
      return
    }
    pdf.value = blob.type === 'application/pdf'
    source.value = URL.createObjectURL(blob)
  } catch {
    if (!pending.signal.aborted) error.value = true
  } finally {
    if (request === pending) loading.value = false
  }
}

watch(() => [props.companyId, props.draft], close)
onUnmounted(release)
</script>

<template>
  <el-button size="small" plain :icon="Picture" @click.stop="open">查看执照</el-button>
  <el-dialog
    :model-value="visible"
    title="营业执照"
    append-to-body
    width="min(760px, calc(100vw - 32px))"
    @update:model-value="close"
  >
    <p v-if="loading" role="status">正在读取营业执照…</p>
    <p v-else-if="error" role="alert">营业执照暂时无法预览，请确认文件已上传并且仍有访问权限。</p>
    <template v-else-if="source">
      <iframe v-if="pdf" :src="source" title="营业执照 PDF" class="license-pdf" />
      <img v-else :src="source" alt="营业执照" class="license-photo" />
      <a v-if="pdf" :href="source" target="_blank" rel="noopener noreferrer" class="pdf-link">在新标签页查看 PDF</a>
    </template>
  </el-dialog>
</template>

<style scoped>
.license-photo {
  display: block;
  max-width: 100%;
  max-height: 68vh;
  object-fit: contain;
  margin: auto;
}
.license-pdf {
  display: block;
  width: 100%;
  height: 65vh;
  border: 1px solid var(--career-line);
  border-radius: 8px;
}
.pdf-link { display: inline-block; margin-top: 10px; text-decoration: underline; }
</style>
