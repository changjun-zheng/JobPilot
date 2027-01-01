<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { getUsageSummary, type UsageSummary } from '@/api/usage'
import { exportMyData } from '@/api/export'
import { getQuota, type QuotaStatus } from '@/api/quota'

const summary = ref<UsageSummary>()
const quota = ref<QuotaStatus>()
const loading = ref(false)
const exporting = ref(false)
const range = ref<[string, string] | null>(null)

const DIM_LABEL: Record<string, string> = {
  EMBEDDING: 'Embedding 调用',
  LLM_TOKEN: 'LLM token',
  AGENT_RUN: 'Agent 调用',
}
const SCEN_LABEL: Record<string, string> = {
  ASK: '引用问答',
  SEARCH: '纯检索',
  AGENT: 'Agent',
  INGEST: '文档导入',
  EVAL: '评测',
}

const quotaPercent = computed(() => {
  const q = quota.value
  if (!q || !q.dailyLimit) return 0
  return Math.min(100, Math.round((q.usedTokens / q.dailyLimit) * 100))
})

const quotaSummary = computed(() => {
  const q = quota.value
  if (!q?.dailyLimit) return '今日 token 配额：已关闭上限（不限量）'
  return `今日 token 配额：已用 ${q.usedTokens.toLocaleString('zh-CN')} / ${q.dailyLimit.toLocaleString('zh-CN')}，剩余 ${q.remainingTokens.toLocaleString('zh-CN')}`
})

/** 0 显示成「—」：区分「这一维度不产生该项」与「有数值」。不写 0 免得误导 */
function fmt(value: number | undefined): string {
  return value ? value.toLocaleString('zh-CN') : '—'
}

async function load() {
  loading.value = true
  try {
    const params: { from?: string; to?: string } = {}
    if (range.value) {
      params.from = range.value[0]
      params.to = range.value[1]
    }
    summary.value = await getUsageSummary(params)
    quota.value = await getQuota()
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

/** 拉取全量数据并触发浏览器下载 JSON 文件 */
async function exportData() {
  exporting.value = true
  try {
    const data = await exportMyData()
    const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    const stamp = new Date().toISOString().slice(0, 10)
    a.href = url
    a.download = `jobpilot-export-${stamp}.json`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
    ElMessage.success(
      `已导出 ${data.applications.length} 条投递、${data.memories.length} 条记忆、${data.conversations.length} 个会话`,
    )
  } catch {
    /* 拦截器已提示 */
  } finally {
    exporting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="account page-shell">
    <div class="page-head">
      <div class="page-head-main">
        <div class="page-eyebrow">ACCOUNT &amp; USAGE</div>
        <h1 class="page-title">账号</h1>
        <p class="page-desc">查看用量与 token 配额，管理并导出属于你的求职数据。</p>
      </div>
      <div class="page-actions">
        <el-date-picker
          v-model="range"
          class="date-range"
          type="daterange"
          value-format="YYYY-MM-DD"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          unlink-panels
          @change="load"
        />
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="metric-grid">
      <div class="metric-card blue">
        <span class="metric-icon">▤</span>
        <div class="metric-main">
          <span class="metric-label">文档数</span>
          <strong>{{ summary?.storage.documents ?? 0 }}</strong>
          <span class="metric-sub">知识库文档</span>
        </div>
      </div>
      <div class="metric-card indigo">
        <span class="metric-icon">Σ</span>
        <div class="metric-main">
          <span class="metric-label">正文字符数</span>
          <strong>{{ (summary?.storage.chars ?? 0).toLocaleString('zh-CN') }}</strong>
          <span class="metric-sub">已导入正文规模</span>
        </div>
      </div>
      <div class="metric-card quota-card" :class="{ exceeded: quota?.exceeded }">
        <div class="quota-top">
          <span class="metric-icon">⚡</span>
          <div class="metric-main">
            <span class="metric-label">今日 token 配额</span>
            <strong v-if="quota?.dailyLimit">
              {{ quota.usedTokens.toLocaleString('zh-CN') }}
              <small>/ {{ quota.dailyLimit.toLocaleString('zh-CN') }}</small>
            </strong>
            <strong v-else>不限量</strong>
          </div>
          <span class="quota-pct">{{ quotaPercent }}%</span>
        </div>
        <div class="quota-bar" aria-hidden="true">
          <span :style="{ width: `${quotaPercent}%` }"></span>
        </div>
        <p class="quota-note">{{ quotaSummary }}。每日 0 点重置；超出上限后 Agent 对话返回 429。</p>
      </div>
    </div>

    <el-card class="panel-card">
      <template #header>
        <div class="card-head">
          <span>用量明细</span>
          <span class="card-sub">按维度与场景拆分</span>
        </div>
      </template>

      <el-table v-loading="loading" :data="summary?.dimensions ?? []" border>
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="scenarios">
              <el-table v-if="row.scenarios.length" :data="row.scenarios" size="small" border>
                <el-table-column label="场景">
                  <template #default="{ row: sc }">{{ SCEN_LABEL[sc.scenario] ?? sc.scenario }}</template>
                </el-table-column>
                <el-table-column label="调用">
                  <template #default="{ row: sc }">{{ fmt(sc.calls) }}</template>
                </el-table-column>
                <el-table-column label="字符数">
                  <template #default="{ row: sc }">{{ fmt(sc.chars) }}</template>
                </el-table-column>
                <el-table-column label="输入 token">
                  <template #default="{ row: sc }">{{ fmt(sc.promptTokens) }}</template>
                </el-table-column>
                <el-table-column label="输出 token">
                  <template #default="{ row: sc }">{{ fmt(sc.completionTokens) }}</template>
                </el-table-column>
              </el-table>
              <span v-else class="muted">区间内该维度无计量行</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="维度">
          <template #default="{ row }">{{ DIM_LABEL[row.dimension] ?? row.dimension }}</template>
        </el-table-column>
        <el-table-column label="调用次数">
          <template #default="{ row }">{{ fmt(row.calls) }}</template>
        </el-table-column>
        <el-table-column label="字符数">
          <template #default="{ row }">{{ fmt(row.chars) }}</template>
        </el-table-column>
        <el-table-column label="输入 token">
          <template #default="{ row }">{{ fmt(row.promptTokens) }}</template>
        </el-table-column>
        <el-table-column label="输出 token">
          <template #default="{ row }">{{ fmt(row.completionTokens) }}</template>
        </el-table-column>
        <el-table-column label="迭代 / 工具">
          <template #default="{ row }">{{ fmt(row.iterations) }} / {{ fmt(row.toolCalls) }}</template>
        </el-table-column>
        <el-table-column label="token 缺失">
          <template #default="{ row }">
            <el-tag v-if="row.tokenUnavailable" type="warning" size="small">
              {{ row.tokenUnavailable }}
            </el-tag>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>

      <el-alert
        class="note"
        type="info"
        :closable="false"
        show-icon
        title="本地模型零成本但仍计量（切换云端时口径不变）；「token 缺失」表示供应商未返回，不做估算。"
      />
    </el-card>

    <el-card class="panel-card">
      <template #header>
        <div class="card-head">
          <span>数据管理</span>
          <span class="card-sub">导出或清理你的个人数据</span>
        </div>
      </template>
      <div class="data-actions">
        <div class="data-item">
          <span class="data-icon">⇩</span>
          <div class="data-copy">
            <strong>导出我的数据</strong>
            <span>导出为 JSON 文件（投递、长期记忆、会话与消息）</span>
          </div>
          <el-button :loading="exporting" @click="exportData">导出我的数据</el-button>
        </div>
        <div class="data-divider"></div>
        <div class="data-item danger">
          <span class="data-icon">!</span>
          <div class="data-copy">
            <strong>注销账号</strong>
            <span>注销账号待实现；完成后将删除账号及全部个人数据。</span>
          </div>
          <el-button disabled type="danger" plain>注销账号</el-button>
        </div>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.date-range {
  max-width: 280px;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr)) minmax(0, 1.55fr);
  gap: 14px;
}

.metric-card {
  display: flex;
  align-items: flex-start;
  gap: 13px;
  padding: 18px 20px;
  border: 1px solid rgba(226, 232, 240, 0.88);
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.94);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03), 0 18px 44px -30px rgba(30, 64, 175, 0.25);
}

.metric-icon {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  border-radius: 12px;
  font-size: 17px;
  font-weight: 700;
}

.metric-card.blue .metric-icon {
  background: #eff6ff;
  color: #2563eb;
}

.metric-card.indigo .metric-icon {
  background: #eef2ff;
  color: #4f46e5;
}

.metric-card.quota-card .metric-icon {
  background: linear-gradient(145deg, #eff6ff, #eef2ff);
  color: #2563eb;
}

.metric-main {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.metric-label {
  color: #64748b;
  font-size: 12px;
  font-weight: 600;
}

.metric-main strong {
  margin-top: 4px;
  color: #0f172a;
  font-size: 25px;
  font-weight: 800;
  line-height: 1.15;
  letter-spacing: -0.02em;
}

.metric-main strong small {
  color: #94a3b8;
  font-size: 13px;
  font-weight: 600;
}

.metric-sub {
  margin-top: 4px;
  color: #94a3b8;
  font-size: 11.5px;
}

.quota-card {
  flex-direction: column;
  gap: 11px;
}

.quota-top {
  display: flex;
  align-items: flex-start;
  gap: 13px;
  width: 100%;
}

.quota-pct {
  margin-left: auto;
  padding: 4px 10px;
  border-radius: 999px;
  background: #eff6ff;
  color: #1d4ed8;
  font-size: 12px;
  font-weight: 700;
}

.quota-bar {
  width: 100%;
  height: 8px;
  overflow: hidden;
  border-radius: 999px;
  background: #e8eef7;
}

.quota-bar span {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #2563eb, #38bdf8);
  transition: width 0.35s ease;
}

.quota-card.exceeded .quota-pct {
  background: #fef2f2;
  color: #dc2626;
}

.quota-card.exceeded .quota-bar span {
  background: linear-gradient(90deg, #f97316, #ef4444);
}

.quota-note {
  margin: 0;
  color: #64748b;
  font-size: 11.5px;
  line-height: 1.55;
}

.card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.card-sub {
  color: #94a3b8;
  font-size: 12px;
  font-weight: 500;
}

.scenarios {
  padding: 8px 16px 12px;
}

.note {
  margin-top: 14px;
}

.data-actions {
  display: flex;
  flex-direction: column;
  gap: 0;
}

.data-item {
  display: flex;
  align-items: center;
  gap: 13px;
  padding: 4px 0;
}

.data-icon {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  flex-shrink: 0;
  border-radius: 11px;
  background: #eff6ff;
  color: #2563eb;
  font-size: 16px;
  font-weight: 700;
}

.data-item.danger .data-icon {
  background: #fff1f2;
  color: #e11d48;
}

.data-copy {
  flex: 1;
  min-width: 0;
}

.data-copy strong {
  display: block;
  color: #0f172a;
  font-size: 13.5px;
  font-weight: 700;
}

.data-copy span {
  display: block;
  margin-top: 2px;
  color: #64748b;
  font-size: 12px;
  line-height: 1.5;
}

.data-divider {
  height: 1px;
  margin: 14px 0;
  background: #eef2f7;
}

.muted {
  color: #94a3b8;
  font-size: 13px;
}

@media (max-width: 1080px) {
  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .quota-card {
    grid-column: span 2;
  }
}

@media (max-width: 640px) {
  .metric-grid {
    grid-template-columns: 1fr;
  }
  .quota-card {
    grid-column: span 1;
  }
  .data-item {
    flex-wrap: wrap;
  }
  .data-copy {
    flex-basis: calc(100% - 56px);
  }
  .date-range {
    max-width: 100%;
    width: 100%;
  }
}
</style>
