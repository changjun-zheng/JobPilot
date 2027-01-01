<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { listCompanies, listPositions, type PlatformCompany, type PlatformPosition } from '@/api/catalog'

const router = useRouter()

const TIER_LABEL: Record<string, string> = {
  BIG_TECH: '大厂',
  MID_TECH: '中厂',
  STARTUP: '初创',
}

const loading = ref(false)
const companies = ref<PlatformCompany[]>([])
const positions = ref<PlatformPosition[]>([])
const filters = reactive({ q: '', position: '' })

/** 标签列是逗号分隔的字符串（管理端按「逗号分隔」录入） */
function tagsOf(company: PlatformCompany): string[] {
  if (!company.tags) return []
  return company.tags
    .split(/[,，]/)
    .map((t) => t.trim())
    .filter(Boolean)
}

async function load() {
  loading.value = true
  try {
    companies.value = await listCompanies({
      q: filters.q.trim() || undefined,
      position: filters.position || undefined,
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
  void load()
}

onMounted(async () => {
  await load()
  try {
    positions.value = await listPositions()
  } catch {
    /* 岗位下拉拿不到不影响公司列表 */
  }
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">找岗位</h1>
        <p class="page-desc">按公司和岗位浏览平台目录；找到目标公司后，可以直接做匹配诊断或来一场模拟面试。</p>
      </div>
      <div class="page-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="panel filter-bar">
      <el-input
        v-model="filters.q"
        class="filter-q"
        placeholder="搜索公司名"
        clearable
        :prefix-icon="Search"
        @keyup.enter="load"
        @clear="load"
      />
      <el-select
        v-model="filters.position"
        class="filter-position"
        placeholder="全部岗位"
        clearable
        filterable
        @change="load"
      >
        <el-option v-for="p in positions" :key="p.id" :value="p.name" :label="p.name" />
      </el-select>
      <el-button type="primary" :loading="loading" @click="load">搜索</el-button>
      <el-button @click="reset">重置</el-button>
    </div>

    <p class="note result-count">
      共 {{ companies.length }} 家公司在架<span v-if="filters.q || filters.position">（已按条件筛选）</span>
    </p>

    <div v-loading="loading" class="job-list">
      <ul v-if="companies.length" class="cards job-cards">
        <li v-for="c in companies" :key="c.id" class="card job-card">
          <div class="card-head">
            <div class="job-title-wrap">
              <div class="card-title">{{ c.name }}</div>
              <div class="card-sub">{{ c.industry || '行业未标注' }}</div>
            </div>
            <span class="status accent">{{ TIER_LABEL[c.tier] ?? c.tier }}</span>
          </div>

          <div v-if="tagsOf(c).length" class="tag-row">
            <span v-for="t in tagsOf(c)" :key="t" class="tag">{{ t }}</span>
          </div>

          <div class="card-foot">
            <button
              type="button"
              class="link-btn"
              @click="router.push({ path: '/match', query: { company: c.id } })"
            >
              匹配诊断
            </button>
            <button
              type="button"
              class="link-btn"
              @click="router.push({ path: '/interview', query: { company: c.id } })"
            >
              去面试
            </button>
          </div>
        </li>
      </ul>
      <div v-else-if="!loading" class="empty">没有符合条件的公司，换个关键词或岗位再试试</div>
    </div>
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
  width: 280px;
}

.filter-position {
  width: 200px;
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
  gap: 12px;
}

.job-title-wrap {
  min-width: 0;
}

.tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.tag {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: var(--radius-sm);
  background: var(--surface-3);
  color: var(--text-2);
  font-size: 12px;
  line-height: 1.6;
  white-space: nowrap;
}

.card-foot {
  gap: 18px;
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

@media (max-width: 900px) {
  .job-cards {
    grid-template-columns: 1fr;
  }

  .filter-q,
  .filter-position {
    width: 100%;
  }
}
</style>
