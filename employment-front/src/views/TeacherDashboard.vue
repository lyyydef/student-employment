<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/utils/request'
import { downloadAuthed } from '@/utils/download'

interface Row {
  studentId:number; name:string; year:number; id:number|null; company:string; title:string
  joinedAt:string; proof:string; submittedAt:string; reason:string; revision:number
}
const info = ref<{teacher:string;major:string;rows:Row[]}>({teacher:'',major:'',rows:[]})
const busy = ref(false)
const keyword=ref('')
const year=ref<number>()
const filter=ref('')
const years=computed(()=>Array.from(new Set(info.value.rows.map(s=>s.year).filter(Boolean))).sort())
const cohort=computed(()=>info.value.rows.filter(s=>!year.value || s.year===year.value))
const count=(rows:Row[])=>new Set(rows.map(s=>s.studentId)).size
const hired=computed(()=>count(cohort.value.filter(s=>s.id)))
const reviewed=computed(()=>count(cohort.value.filter(s=>s.proof==='APPROVED')))
const pending=computed(()=>cohort.value.filter(s=>s.proof==='PENDING').length)
const proofState=(s:Row)=>!s.id?'未录用':s.proof==='APPROVED'?'已通过':s.proof==='RETURNED'?'已退回':s.proof==='PENDING'?'待审核':'未提交'
const rows=computed(()=>cohort.value.filter(s=>(!filter.value || proofState(s)===filter.value)
  && [s.name,s.company,s.title].some(t=>t?.toLowerCase().includes(keyword.value.toLowerCase()))))
async function load() {
  busy.value=true
  try { info.value=await http.get<typeof info.value>('/teacher/roster') }
  finally { busy.value=false }
}
onMounted(load)
async function review(s:Row,approve:boolean) {
  let reason=''
  if (approve) {
    if (!await ElMessageBox.confirm('确认通过 '+s.name+' 的就业证明？',s.company).catch(()=>false)) return
  } else {
    const answer=await ElMessageBox.prompt('请告诉学生需要补正的内容','退回 '+s.name+' 的证明',
      {inputType:'textarea',inputValidator:v=>!!v?.trim() && v.length<=200 || '请填写 200 字以内的原因'}).catch(()=>null)
    if (!answer) return
    reason=answer.value.trim()
  }
  busy.value=true
  try {
    await http.put('/teacher/proofs/'+s.id,{approve,reason,revision:s.revision})
    ElMessage.success('审核结果已发送至学生通知中心')
    await load()
  } finally { busy.value=false }
}
function download(s:Row) {
  downloadAuthed('/api/v1/proofs/'+s.id+'/download',s.name+'-就业证明.pdf').catch(e=>ElMessage.error(e.message))
}
function exportRows() {
  const data = [['学生编号','姓名','专业','毕业年份','企业','职位','实际入职确认','证明状态','提交时间','退回原因'],
    ...rows.value.map(s=>[s.studentId,s.name,info.value.major,s.year,s.company,s.title,s.joinedAt,proofState(s),s.submittedAt,s.reason])]
  const quote=(value:unknown)=>{
    const cell=String(value??'').replace(/[\r\n\t]/g,' ').replace(/"/g,'""')
    return '"' + (/^\s*[=+@-]/.test(cell) ? "'" : '') + cell + '"'
  }
  const csv=data.map(line=>line.map(quote).join(',')).join('\r\n')
  const a=document.createElement('a')
  a.download=info.value.major+'-就业去向.csv'
  a.href=URL.createObjectURL(new Blob(['\uFEFF',csv],{type:'text/csv;charset=utf-8'}))
  a.click()
  setTimeout(()=>URL.revokeObjectURL(a.href),1000)
}
</script>
<template>
  <section class="career-tools" v-loading="busy">
    <div class="line">
      <div><h2>{{ info.major }} · 就业工作台</h2><p>{{ info.teacher }} 老师，以下为本专业学生在平台内的录用记录。</p></div>
      <div class="actions"><el-select v-model="year" aria-label="毕业年份" placeholder="全部毕业年份" clearable style="width:150px">
        <el-option v-for="y in years" :key="y" :value="y" :label="y+' 届'" />
      </el-select><el-button @click="load">刷新</el-button></div>
    </div>
    <div class="stats">
      <div class="box">学生人数<strong>{{ count(cohort) }}</strong></div>
      <div class="box">已接受录用<strong>{{ hired }}</strong></div>
      <div class="box">未录用<strong>{{ count(cohort)-hired }}</strong></div>
      <div class="box">证明已通过<strong>{{ reviewed }}</strong></div>
    </div>
    <div class="box">
      <div class="line"><h3>学生去向 · {{ pending }} 份证明待审核</h3>
        <el-button :disabled="!rows.length" @click="exportRows">导出当前名单（CSV）</el-button></div>
      <div class="actions">
        <el-input v-model.trim="keyword" clearable style="max-width:260px" placeholder="搜索姓名、企业或职位" />
        <el-select v-model="filter" clearable placeholder="全部状态" style="width:145px">
          <el-option v-for="x in ['未录用','未提交','待审核','已退回','已通过']" :key="x" :value="x" />
        </el-select>
        <small>共 {{ count(rows) }} 人 · {{ rows.length }} 条记录</small>
      </div>
      <div v-if="rows.length" class="scroll">
        <table><thead><tr><th>学生</th><th>毕业年份</th><th>录用企业与职位</th><th>就业证明</th><th>操作</th></tr></thead>
          <tbody><tr v-for="s in rows" :key="s.studentId+'-'+s.id">
            <td>{{ s.name }}<p>#{{ s.studentId }}</p></td><td>{{ s.year || '未填写' }}</td>
            <td>{{ s.company || '—' }}<p>{{ s.title }} {{ s.joinedAt ? '· 已入职' : '' }}</p></td>
            <td><el-tag :type="s.proof==='PENDING'?'warning':s.proof==='APPROVED'?'success':'info'">{{ proofState(s) }}</el-tag>
              <p v-if="s.submittedAt">{{ s.submittedAt.slice(0,10) }} · 第 {{ s.revision }} 版</p><p v-if="s.reason">{{ s.reason }}</p></td>
            <td style="min-width:170px"><div class="line" v-if="s.proof">
              <el-button link type="primary" @click="download(s)">下载证明</el-button>
              <template v-if="s.proof==='PENDING'"><el-button link type="success" @click="review(s,true)">通过</el-button>
                <el-button link type="danger" @click="review(s,false)">退回</el-button></template>
            </div><span v-else>—</span></td>
          </tr></tbody>
        </table>
      </div>
      <el-empty v-else description="暂无符合条件的学生" />
    </div>
  </section>
</template>
<style scoped lang="scss">
@use './career-tools';
</style>
