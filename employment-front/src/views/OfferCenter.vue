<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { applicationsApi } from '@/api/application'
import { http } from '@/utils/request'
import { downloadAuthed } from '@/utils/download'

interface Letter {
  id:number; status:string; candidate:string; company:string; title:string; pay:string; workplace:string
  startsOn:string; probation:string; instructions:string; issuedAt:string; deadline:string; joinedAt:string
  extension:string; reason:string; proof:string; review:string
}
const student = useUserStore().roleKey === 'STUDENT'
const route = useRoute()
const records = ref<Letter[]>([])
const current = ref<Letter>()
const busy = ref(false)
const filter = ref('')
const display = computed(() => records.value.filter(r => !filter.value || state(r) === filter.value))
function state(r:Letter) { return r.joinedAt ? '已入职' : r.status === 'HIRED' ? '待入职' : '待确认' }
const stamp = (value:string) => value?.replace('T',' ').slice(0,16)
async function load() {
  busy.value = true
  try { records.value = await http.get<Letter[]>('/offers') }
  finally { busy.value = false }
}
onMounted(async () => { await load(); current.value = records.value.find(r => r.id === Number(route.query.id)) })

async function act(task:()=>Promise<unknown>) {
  if (busy.value) return
  busy.value = true
  try {
    await task()
    current.value = undefined
    ElMessage.success('已更新')
    await load()
  } finally { busy.value = false }
}
async function decide(r:Letter, action:'accept'|'reject'|'join'|'approve'|'deny') {
  const title = { accept:'接受 Offer',reject:'拒绝 Offer',join:'确认已入职',approve:'同意延期',deny:'拒绝延期' }[action]
  const detail = action === 'approve' ? '确认后学生将重新获得 3 天答复时间。' :
    action === 'deny' ? '原确认期限不变。' : '提交后无法撤销。'
  if (!await ElMessageBox.confirm(r.company+' · '+r.title+' · '+r.candidate+'，'+detail,title,
    {confirmButtonText:title,cancelButtonText:'取消'}).catch(()=>false)) return
  await act(() => action === 'accept' || action === 'reject' ? applicationsApi.confirmOffer(r.id, action === 'accept') :
    http.put('/offers/'+r.id+(action === 'join' ? '/join' : '/extension?approve='+(action === 'approve'))))
}
async function extend(r:Letter) {
  const result = await ElMessageBox.prompt('每份通知书仅可申请一次。审批前原期限仍有效。','申请延期',
    {inputType:'textarea', inputValidator:s => !!s?.trim() && s.length<=200 || '请填写原因，最多 200 字'}).catch(()=>null)
  if (result) await act(() => http.post('/offers/'+r.id+'/extension',{reason:result.value}))
}
async function upload(r:Letter,e:Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (file.size > 5242880 || !file.name.toLowerCase().endsWith('.pdf')) return ElMessage.warning('请选择 5 MB 以内的 PDF')
  if (!await ElMessageBox.confirm('「'+file.name+'」将交由当前专业的指导老师审核。提交后仅被退回时可替换。','提交就业证明').catch(()=>false)) return
  const data = new FormData()
  data.append('file',file)
  await act(() => http.upload('/students/me/proofs/'+r.id,data))
}
const paper = ref<HTMLElement>()
function printLetter() {
  if (!paper.value) return
  const sheet = paper.value.cloneNode(true) as HTMLElement
  sheet.classList.add('letter-print')
  document.body.appendChild(sheet)
  try { window.print() } finally { sheet.remove() }
}
function download(id:number) {
  downloadAuthed('/api/v1/proofs/'+id+'/download','就业证明-'+id+'.pdf').catch(e => ElMessage.error(e.message))
}
</script>

<template>
  <section class="career-tools" v-loading="busy">
    <div class="line">
      <div><h2>录用与入职</h2><p>{{ student ? '核对录用条件，确认去向并提交就业证明。' : '在终面反馈中勾选正式通知书，在此处理延期和入职。' }}</p></div>
      <el-button @click="load">刷新</el-button>
    </div>
    <div class="actions">
      <el-radio-group v-model="filter" size="small">
        <el-radio-button value="">全部 {{ records.length }}</el-radio-button>
        <el-radio-button v-for="s in ['待确认','待入职','已入职']" :key="s" :value="s">{{ s }} {{ records.filter(r=>state(r)===s).length }}</el-radio-button>
      </el-radio-group>
    </div>
    <div v-if="student && display.length>1" class="box scroll">
      <h3>录用条件对比</h3>
      <table><thead><tr><th>企业与职位</th><th>薪资待遇</th><th>工作地点</th><th>试用期</th><th>入职日期</th></tr></thead>
        <tbody><tr v-for="r in display" :key="r.id"><td>{{ r.company }} · {{ r.title }}</td><td>{{ r.pay || '待沟通' }}</td><td>{{ r.workplace || '待沟通' }}</td><td>{{ r.probation || '待沟通' }}</td><td>{{ r.startsOn || '待沟通' }}</td></tr></tbody>
      </table>
    </div>
    <el-empty v-if="!busy && !display.length" description="暂无相关录用记录" />
    <div class="grid">
      <article v-for="r in display" :key="r.id" class="box">
        <div class="line"><h3>{{ r.title }}</h3><el-tag>{{ state(r) }}</el-tag></div>
        <p>{{ student ? r.company : r.candidate }}</p>
        <div class="money">{{ r.pay || '薪资待沟通' }}</div>
        <p>{{ r.workplace || '工作地点待沟通' }} · {{ r.startsOn ? r.startsOn + ' 入职' : '日期待沟通' }}</p>
        <p v-if="r.joinedAt">实际入职确认于 {{ stamp(r.joinedAt) }}</p>
        <template v-if="r.status==='OFFER_PENDING'">
          <p>答复截止 {{ stamp(r.deadline) }}</p>
          <p v-if="r.extension" class="hint">{{ r.extension==='PENDING' ? '延期申请待处理，原期限仍有效' : r.extension==='APPROVED' ? '延期已通过' : '延期未通过' }} · {{ r.reason }}</p>
        </template>
        <div class="actions">
          <el-button type="primary" @click="current=r">{{ r.startsOn ? '查看通知书' : '录用详情' }}</el-button>
          <template v-if="r.status==='OFFER_PENDING'">
            <el-button v-if="student && r.startsOn && !r.extension" @click="extend(r)">申请延期</el-button>
            <template v-if="!student && r.extension==='PENDING'">
              <el-button @click="decide(r,'approve')">同意延期</el-button><el-button @click="decide(r,'deny')">拒绝延期</el-button>
            </template>
          </template>
          <el-button v-else-if="!student && !r.joinedAt" type="success" @click="decide(r,'join')">确认已入职</el-button>
        </div>
        <template v-if="student && r.status==='HIRED'">
          <el-divider />
          <h4>就业证明 · {{ !r.proof ? '未提交' : r.proof==='PENDING' ? '审核中' : r.proof==='APPROVED' ? '已通过' : '已退回' }}</h4>
          <p v-if="r.review">退回原因 · {{ r.review }}</p>
          <div class="actions">
            <label v-if="!r.proof || r.proof==='RETURNED'" class="upload">{{ r.proof ? '重新提交' : '上传证明' }} · PDF ≤ 5 MB
              <input type="file" accept=".pdf" :disabled="busy" @change="upload(r,$event)" />
            </label>
            <el-button v-if="r.proof" link @click="download(r.id)">下载证明</el-button>
          </div>
        </template>
      </article>
    </div>
    <el-dialog :model-value="!!current" width="min(660px,94vw)" append-to-body @close="current=undefined" title="录用详情">
      <article v-if="current" ref="paper" class="offer-paper">
        <h2>{{ current.startsOn ? '录用通知书' : '录用信息' }}</h2>
        <p>{{ current.candidate }}，您好！</p>
        <p>我们诚邀您加入{{ current.company }}，担任「{{ current.title }}」。</p>
        <p>薪资待遇　{{ current.pay || '待沟通' }}<br>工作地点　{{ current.workplace || '待沟通' }}<br>入职日期　{{ current.startsOn || '待沟通' }}<br>试用期限　{{ current.probation || '待沟通' }}</p>
        <p v-if="current.instructions">{{ current.instructions }}</p>
        <p v-if="current.status==='OFFER_PENDING'">请于 {{ stamp(current.deadline) }} 前答复。</p>
        <p style="text-align:right">{{ current.company }}<br>{{ current.startsOn ? stamp(current.issuedAt) : '具体条款请与企业核实' }}</p>
      </article>
      <template #footer>
        <el-button v-if="current?.startsOn" @click="printLetter">打印 / 存为 PDF</el-button>
        <template v-if="student && current?.status==='OFFER_PENDING'">
          <el-button :disabled="busy" @click="decide(current,'reject')">拒绝</el-button>
          <el-button type="primary" :disabled="busy" @click="decide(current,'accept')">接受 Offer</el-button>
        </template>
      </template>
    </el-dialog>

  </section>
</template>

<style scoped lang="scss">
@use './career-tools';
.upload { position:relative; color:#215a85; cursor:pointer; input { position:absolute; inset:0; opacity:0; width:100%; cursor:pointer; } }
.offer-paper { border-top:4px solid #192944; padding:20px; line-height:2; color:#152940; white-space:pre-wrap; overflow-wrap:anywhere; }
.offer-paper h2 { text-align:center; letter-spacing:5px; }
.offer-paper p { margin:16px 0; }
.letter-print { display:none; }
@media print { .letter-print { display:block; } }
</style>
<style>
@media print {
  body:has(> .letter-print) > :not(.letter-print) { display:none!important; }
  body:has(> .letter-print) { overflow:visible!important; }
}
</style>
