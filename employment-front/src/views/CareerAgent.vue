<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { http } from '@/utils/request'
import { aiStream } from '@/api/ai'
import { jobTypes, type JobVO } from '@/api/job'

interface Ranked {
  job:JobVO; strengths:string[]; gaps:string[]
  fit:{ totalScore:number; majorDetail:string; skillDetail:string; rating:string }
}
const route=useRoute()
const question=ref('')
const busy=ref(false)
const results=ref<Ranked[]>([])
const total=ref(0)
const filters=reactive({keyword:'',city:'',jobType:'',industry:'',minSalary:undefined as number|undefined})
const selected=ref<Ranked>()
const panel=ref<HTMLElement>()
const advice=ref('')
const provider=ref('')
const analyzing=ref(false)
const limit=ref(6)
let request:AbortController|undefined
const commonGaps=computed(()=>{
  const counts=new Map<string,number>()
  for (const r of results.value) for (const gap of r.gaps) counts.set(gap,(counts.get(gap)||0)+1)
  return [...counts].sort((a,b)=>b[1]-a[1]).slice(0,5)
})
function focus(r?:Ranked) {
  request?.abort()
  selected.value=r
  advice.value=''
  provider.value=''
  analyzing.value=false
}
let seq=0
async function find(mode:'ask'|'filter'|'preference') {
  const token=++seq
  busy.value=true
  focus()
  results.value=[]
  total.value=0
  try {
    const data=await http.post<{results:Ranked[];filters:typeof filters;total:number}>('/students/me/agent',
      mode==='ask'?{question:question.value}:mode==='preference'?{preference:true}:{...filters,keyword:filters.keyword||'',city:filters.city||''})
    if (token!==seq) return
    const f=data.filters
    Object.assign(filters,{keyword:f.keyword||'',city:f.city||'',industry:f.industry||'',jobType:f.jobType||'',minSalary:f.minSalary??undefined})
    results.value=data.results
    total.value=data.total
    limit.value=6
    focus(results.value[0])
  } finally { if(token===seq) busy.value=false }
}
watch(()=>route.query.q,q=>{
  question.value=typeof q==='string'?q.slice(0,300):''
  void find(question.value?'ask':'preference')
},{immediate:true})
async function analyze() {
  if (!selected.value) return
  focus(selected.value)
  const current=new AbortController()
  request=current
  analyzing.value=true
  try {
    await aiStream('/ai/job-fit',{jobId:selected.value.job.id},{
      onDelta:t=>{ if (!current.signal.aborted) advice.value+=t },
      onProvider:p=>{ if (!current.signal.aborted) provider.value=p },
      onError:msg=>{ if (!current.signal.aborted) advice.value=msg },
    },current.signal)
  } finally { if (current===request) analyzing.value=false }
}
onBeforeUnmount(()=>request?.abort())
</script>

<template>
  <section class="career-tools">
    <h2>AI 求职助手</h2>
    <p>说出你的目标，按默认简历匹配在招职位。投递由你亲自确认。</p>
    <div class="box">
      <div class="line"><el-input v-model.trim="question" clearable maxlength="300" style="flex:1;min-width:210px" placeholder="帮我找上海月薪 8000 以上的 Java 实习岗位" @keyup.enter="find('ask')" />
        <el-button type="primary" :loading="busy" @click="find('ask')">帮我找岗位</el-button>
        <el-button @click="question='';find('preference')">使用求职意向</el-button></div>
      <div class="actions">
        <el-input v-model.trim="filters.keyword" maxlength="60" clearable placeholder="岗位或技能" style="width:158px" />
        <el-input v-model.trim="filters.city" maxlength="40" clearable placeholder="城市" style="width:115px" />
        <el-select v-model="filters.jobType" clearable placeholder="工作类型" style="width:125px"><el-option v-for="t in jobTypes" :key="t" :value="t" /></el-select>
        <el-input v-model.trim="filters.industry" maxlength="50" placeholder="行业" clearable style="width:115px" />
        <el-input-number v-model="filters.minSalary" :controls="false" :min="0" :max="1000000" :precision="0" placeholder="最低月薪（元）" style="width:150px" />
        <el-button @click="find('filter')">按条件筛选</el-button>
      </div>
      <small>自动识别常见城市、岗位、技能、工作类型和月薪下限。请核对上方条件，必要时手动调整。</small>
    </div>
    <div v-loading="busy">
      <el-empty v-if="!busy && !results.length" description="未找到可投职位，试试放宽城市或薪资条件">
        <el-button @click="question='';find('ask')">查看全部在招职位</el-button>
      </el-empty>
      <template v-if="selected">
        <div class="box" ref="panel">
          <div class="line"><h3>竞争力分析 · {{ selected.job.title }}</h3><el-tag>{{ selected.fit.rating }} · {{ selected.fit.totalScore }} 分</el-tag></div>
          <p>{{ selected.job.companyName }} · 专业 {{ selected.fit.majorDetail }} · 技能 {{ selected.fit.skillDetail }}</p>
          <el-progress :percentage="selected.fit.totalScore" :show-text="false" :stroke-width="8" color="#23684d" style="margin:12px 0" />
          <p>简历已覆盖的职位标签 · {{ selected.strengths.join('、') || '暂无重合标签' }}</p>
          <p>简历未体现的标签 · {{ selected.gaps.join('、') || '暂无额外标签' }}</p>
          <div v-if="commonGaps.length" class="hint">这些技能在结果中经常出现，建议优先核对项目经历<br>
            <el-tag v-for="[skill,count] in commonGaps" :key="skill" style="margin:5px 6px 0 0">{{ skill }} · {{ count }} 个职位</el-tag>
          </div>
          <div class="actions">
            <el-button type="primary" :loading="analyzing" @click="analyze">AI 分析简历与岗位</el-button>
            <el-button @click="$router.push('/student/resume')">完善简历</el-button>
            <small v-if="provider">{{ provider==='MOCK' ? '模拟结果' : provider }}</small>
          </div>
          <p class="hint" v-if="advice">{{ advice }}</p>
        </div>
        <div class="actions"><h3>推荐职位 · {{ results.length }}</h3><small>按专业与任职要求匹配分排序{{ total>100 ? '，取前 100 条搜索结果分析' : '' }}，分数仅供参考。</small></div>
        <div class="grid">
          <article class="box" v-for="r in results.slice(0,limit)" :key="r.job.id" :class="{picked:selected.job.id===r.job.id}">
            <div class="line"><h3>{{ r.job.title }}</h3><strong class="money">{{ r.job.salary || '面议' }}</strong></div>
            <p>{{ [r.job.companyName,r.job.conditions?.city,r.job.conditions?.jobType].filter(Boolean).join(' · ') }}</p>
            <small>匹配 {{ r.fit.totalScore }} 分 · {{ r.strengths.join(' / ') || r.fit.rating }}</small>
            <div class="actions"><el-button @click="focus(r);panel?.scrollIntoView({block:'center'})">分析此岗位</el-button>
              <el-button type="primary" @click="$router.push('/student/jobs/'+r.job.id)">查看并投递</el-button></div>
          </article>
        </div>
        <el-button v-if="limit<results.length" style="margin-top:14px" @click="limit+=6">更多职位</el-button>
      </template>
    </div>
  </section>
</template>
<style scoped lang="scss">
@use './career-tools';
.career-tools .picked { border-color:#257453; }
</style>
