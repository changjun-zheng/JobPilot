<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { listCompanies, listPositions, type PlatformCompany, type PlatformPosition } from '@/api/catalog'
import { getJob, listJobs, type JobDetail, type JobSummary } from '@/api/jobs'

const router = useRouter()

const TIER_LABEL: Record<string, string> = {
  BIG_TECH: '大厂',
  MID_TECH: '中厂',
  STARTUP: '初创',
}

const loading = ref(false)
const jobs = ref<JobSummary[]>([])
const positions = ref<PlatformPosition[]>([])
const companies = ref<PlatformCompany[]>([])
const filters = reactive({ q: '', position: '', companyId: '' })

const jdVisible = ref(false)
const jdLoading = ref(false)
const activeJob = ref<JobDetail | null>(null)

async function load() {
  loading.value = true
  try {
    jobs.value = await listJobs({
      q: filters.q.trim() || undefined,
      position: filters.position || undefined,
      companyId: filters.companyId || undefined,
    })
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

function reset() {
  filters.q = ''
  filters.position = ''
  filters.companyId = ''
  void load()
}

/** 查看 JD：列表只有摘要，点开时按 id 取详情（带 JD 原文） */
async function openJd(job: JobSummary) {
  jdVisible.value = true
  jdLoading.value = true
  activeJob.value = null
  try {
    activeJob.value = await getJob(job.id)
  } catch {
    jdVisible.value = false // 已下架 / 公司下架等由拦截器提示
  } finally {
    jdLoading.value = false
  }
}

/** 带着职位去匹配：/match 读取 ?job= 预填公司、岗位名与 JD */
function goMatch(jobId: string) {
  jdVisible.value = false
  router.push({ path: '/match', query: { job: jobId } })
}

function goInterview(companyId: string) {
  router.push({ path: '/interview', query: { company: companyId } })
}

onMounted(async () => {
  await load()
  try {
    const [ps, cs] = await Promise.all([listPositions(), listCompanies()])
    positions.value = ps
    companies.value = cs
  } catch {
    /* 岗位 / 公司下拉拿不到不影响职位列表 */
  }
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">找岗位</h1>
        <p class="page-desc">浏览平台在架的职位与 JD：可以直接做匹配诊断，或者以这家公司来一场模拟面试。</p>
      </div>
      <div class="page-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="panel filter-bar">
      <el-input
        v-model="filters.q"
        class="filter-q"
        placeholder="搜索职位名或公司名"
        clearable
        :prefix-icon="Search"
        @keyup.enter="load"
        @clear="load"
      />
      <el-select
        v-model="filters.position"
        class="filter-select"
        placeholder="全部岗位"
        clearable
        filterable
        @change="load"
      >
        <el-option v-for="p in positions" :key="p.id" :value="p.name" :label="p.name" />
      </el-select>
      <el-select
        v-model="filters.companyId"
        class="filter-select"
        placeholder="全部公司"
        clearable
        filterable
        @change="load"
      >
        <el-option v-for="c in companies" :key="c.id" :value="c.id" :label="c.name" />
      </el-select>
      <el-button type="primary" :loading="loading" @click="load">搜索</el-button>
      <el-button @click="reset">重置</el-button>
    </div>

    <p class="note result-count">
      共 {{ jobs.length }} 个在架职位<span v-if="filters.q || filters.position || filters.companyId">（已按条件筛选）</span>
    </p>

    <div v-loading="loading" class="job-list">
      <ul v-if="jobs.length" class="cards job-cards">
        <li v-for="job in jobs" :key="job.id" class="card job-card">
          <div class="card-head">
            <div class="job-title-wrap">
              <div class="card-title">{{ job.title }}</div>
              <div class="card-sub">
                {{ job.companyName }}
                <span v-if="job.location"> · {{ job.location }}</span>
              </div>
            </div>
            <span class="status accent">{{ TIER_LABEL[job.companyTier] ?? job.companyTier }}</span>
          </div>

          <p class="job-excerpt">{{ job.excerpt }}</p>

          <div class="card-foot">
            <button type="button" class="link-btn" @click="openJd(job)">查看 JD</button>
            <button type="button" class="link-btn" @click="goMatch(job.id)">匹配诊断</button>
            <button type="button" class="link-btn" @click="goInterview(job.companyId)">去面试</button>
          </div>
        </li>
      </ul>
      <div v-else-if="!loading" class="empty">没有符合条件的职位，换个关键词、岗位或公司再试试</div>
    </div>

    <el-dialog
      v-model="jdVisible"
      :title="activeJob ? `${activeJob.companyName} · ${activeJob.title}` : '职位详情'"
      width="640px"
      class="jd-dialog"
    >
      <div v-loading="jdLoading" class="jd-body">
        <template v-if="activeJob">
          <div class="jd-meta">
            <span class="status accent">{{ TIER_LABEL[activeJob.companyTier] ?? activeJob.companyTier }}</span>
            <span class="note">{{ activeJob.location || '地点未标注' }}</span>
          </div>
          <pre class="jd-text">{{ activeJob.jobDescription }}</pre>
        </template>
      </div>
      <template #footer>
        <el-button @click="jdVisible = false">关闭</el-button>
        <el-button v-if="activeJob" type="primary" @click="goMatch(activeJob.id)">匹配诊断</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.filter-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 14px 16px;
}

.filter-q {
  width: 260px;
}

.filter-select {
  width: 170px;
}

.result-count {
  margin-top: -6px;
}

.job-list {
  min-height: 80px;
}

.job-cards {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.job-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.job-title-wrap {
  min-width: 0;
}

.job-excerpt {
  margin: 0;
  color: var(--text-2);
  font-size: 13.5px;
  line-height: 1.7;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.card-foot {
  gap: 18px;
  margin-top: auto;
}

.link-btn {
  padding: 0;
  border: none;
  background: none;
  color: var(--accent);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
}

.link-btn:hover {
  text-decoration: underline;
}

.jd-body {
  min-height: 96px;
}

.jd-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.jd-text {
  margin: 0;
  max-height: 52vh;
  overflow: auto;
  padding: 14px 16px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm, 10px);
  background: var(--surface-2, #f8fafc);
  color: var(--text);
  font-family: inherit;
  font-size: 13.5px;
  line-height: 1.8;
  white-space: pre-wrap;
  word-break: break-word;
}

:deep(.jd-dialog) {
  max-width: 92vw;
}

@media (max-width: 900px) {
  .job-cards {
    grid-template-columns: 1fr;
  }

  .filter-q,
  .filter-select {
    width: 100%;
  }
}
</style>
