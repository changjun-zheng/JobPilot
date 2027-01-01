<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getUsageSummary, type UsageSummary } from '@/api/usage'
import { exportMyData } from '@/api/export'
import { getQuota, type QuotaStatus } from '@/api/quota'
import { getPlan, redeemCode, type PlanView } from '@/api/billing'
import { deleteAccount } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const auth = useAuthStore()

const summary = ref<UsageSummary>()
const quota = ref<QuotaStatus>()
const plan = ref<PlanView>()
const redeemInput = ref('')
const redeeming = ref(false)
const loading = ref(false)
const exporting = ref(false)
const range = ref<[string, string] | null>(null)

// 注销账号：两步确认（输入确认语 + 当前密码），均由服务端复核
const deleteVisible = ref(false)
const deleteConfirm = ref('')
const deletePassword = ref('')
const deleting = ref(false)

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
  if (!q?.dailyLimit) return '未设置每日上限'
  if (q.exceeded) return '已超出上限，Agent 对话会返回 429；每日 0 点重置'
  return `剩余 ${q.remainingTokens.toLocaleString('zh-CN')}，每日 0 点重置`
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
    plan.value = await getPlan().catch(() => undefined)
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

/** 兑换码：演示模式，不接支付渠道 */
async function redeem() {
  const code = redeemInput.value.trim()
  if (!code) {
    ElMessage.warning('请输入兑换码')
    return
  }
  redeeming.value = true
  try {
    plan.value = await redeemCode(code)
    redeemInput.value = ''
    ElMessage.success('兑换成功，套餐有效期已更新')
  } catch {
    /* 兑换码无效等由拦截器提示 */
  } finally {
    redeeming.value = false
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

function openDelete() {
  deleteConfirm.value = ''
  deletePassword.value = ''
  deleteVisible.value = true
}

async function submitDelete() {
  if (deleteConfirm.value.trim() !== '注销账号') {
    ElMessage.warning('请输入「注销账号」四个字确认')
    return
  }
  if (!deletePassword.value) {
    ElMessage.warning('请输入当前密码')
    return
  }
  deleting.value = true
  try {
    const result = await deleteAccount(deleteConfirm.value.trim(), deletePassword.value)
    deleteVisible.value = false
    ElMessage.success(`账号已注销，共清除 ${result.totalRows} 条数据`)
    auth.clear()
    await router.push({ name: 'login' })
  } catch {
    /* 密码错误 / 确认语不匹配由拦截器提示 */
  } finally {
    deleting.value = false
  }
}
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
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
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="stats">
      <div class="stat">
        <span class="stat-label">文档数</span>
        <strong class="stat-value num">{{ (summary?.storage.documents ?? 0).toLocaleString('zh-CN') }}</strong>
        <span class="stat-sub">知识库文档</span>
      </div>
      <div class="stat">
        <span class="stat-label">正文字符数</span>
        <strong class="stat-value num">{{ (summary?.storage.chars ?? 0).toLocaleString('zh-CN') }}</strong>
        <span class="stat-sub">已导入正文规模</span>
      </div>
      <div class="stat stat-quota" :class="{ exceeded: quota?.exceeded }">
        <span class="stat-label">今日 token 配额</span>
        <strong v-if="quota?.dailyLimit" class="stat-value num">
          {{ quota.usedTokens.toLocaleString('zh-CN') }}
          <small>/ {{ quota.dailyLimit.toLocaleString('zh-CN') }}</small>
        </strong>
        <strong v-else class="stat-value">不限量</strong>
        <div
          class="quota-bar"
          role="progressbar"
          aria-label="今日 token 配额使用率"
          :aria-valuenow="quotaPercent"
          aria-valuemin="0"
          aria-valuemax="100"
        >
          <span :style="{ width: `${quotaPercent}%` }"></span>
        </div>
        <span class="stat-sub">{{ quotaSummary }}</span>
      </div>
    </div>

    <section>
      <h2 class="section-title">用量明细</h2>
      <el-table v-loading="loading" :data="summary?.dimensions ?? []" empty-text="所选区间内没有计量记录">
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="scenarios">
              <el-table v-if="row.scenarios.length" :data="row.scenarios" size="small" class="is-plain">
                <el-table-column label="场景">
                  <template #default="{ row: sc }">{{ SCEN_LABEL[sc.scenario] ?? sc.scenario }}</template>
                </el-table-column>
                <el-table-column label="调用" align="right">
                  <template #default="{ row: sc }">{{ fmt(sc.calls) }}</template>
                </el-table-column>
                <el-table-column label="字符数" align="right">
                  <template #default="{ row: sc }">{{ fmt(sc.chars) }}</template>
                </el-table-column>
                <el-table-column label="输入 token" align="right">
                  <template #default="{ row: sc }">{{ fmt(sc.promptTokens) }}</template>
                </el-table-column>
                <el-table-column label="输出 token" align="right">
                  <template #default="{ row: sc }">{{ fmt(sc.completionTokens) }}</template>
                </el-table-column>
              </el-table>
              <span v-else class="muted">区间内该维度无计量行</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="维度" min-width="130">
          <template #default="{ row }">
            <span class="cell-strong">{{ DIM_LABEL[row.dimension] ?? row.dimension }}</span>
          </template>
        </el-table-column>
        <el-table-column label="调用次数" align="right">
          <template #default="{ row }">{{ fmt(row.calls) }}</template>
        </el-table-column>
        <el-table-column label="字符数" align="right">
          <template #default="{ row }">{{ fmt(row.chars) }}</template>
        </el-table-column>
        <el-table-column label="输入 token" align="right">
          <template #default="{ row }">{{ fmt(row.promptTokens) }}</template>
        </el-table-column>
        <el-table-column label="输出 token" align="right">
          <template #default="{ row }">{{ fmt(row.completionTokens) }}</template>
        </el-table-column>
        <el-table-column label="迭代 / 工具" align="right">
          <template #default="{ row }">{{ fmt(row.iterations) }} / {{ fmt(row.toolCalls) }}</template>
        </el-table-column>
        <el-table-column label="token 缺失" align="right">
          <template #default="{ row }">
            <span v-if="row.tokenUnavailable" class="status warn num">{{ row.tokenUnavailable }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>
      <p class="note table-note">
        本地模型零成本但仍计量（切换云端时口径不变）；「token 缺失」表示供应商未返回，不做估算。
      </p>
    </section>

    <section>
      <h2 class="section-title">订阅套餐</h2>
      <div class="panel panel-pad plan-panel">
        <div class="plan-head">
          <div class="plan-title-wrap">
            <strong class="plan-name">{{ plan?.plan === 'PRO' ? 'PRO 会员' : '免费版' }}</strong>
            <span class="note">
              {{ plan?.expiresAt ? `有效期至 ${plan.expiresAt.slice(0, 10)}` : '未开通付费套餐' }}
            </span>
          </div>
          <ul class="plan-features">
            <li v-for="f in plan?.features ?? []" :key="f">{{ f }}</li>
          </ul>
        </div>
        <div class="redeem-row">
          <el-input
            v-model="redeemInput"
            class="redeem-input"
            placeholder="输入兑换码，如 JOBPILOT-PRO-30"
            @keyup.enter="redeem"
          />
          <el-button :loading="redeeming" @click="redeem">兑换</el-button>
        </div>
        <p class="note">演示模式：暂不接支付渠道，兑换码 JOBPILOT-PRO-30 / JOBPILOT-PRO-365 可延长 PRO 有效期。</p>
      </div>
    </section>

    <section>
      <h2 class="section-title">数据管理</h2>
      <div class="data-list">
        <div class="data-row">
          <div class="data-copy">
            <strong>导出我的数据</strong>
            <span>导出为 JSON 文件（投递、长期记忆、会话与消息）</span>
          </div>
          <el-button :loading="exporting" @click="exportData">导出我的数据</el-button>
        </div>
        <div class="data-row">
          <div class="data-copy">
            <strong>注销账号</strong>
            <span>永久删除账号及全部个人数据（投递、记忆、会话、知识库、画像、面试与用量），不可恢复。</span>
          </div>
          <el-button type="danger" plain @click="openDelete">注销账号</el-button>
        </div>
      </div>
    </section>

    <el-dialog v-model="deleteVisible" title="注销账号" width="440px">
      <p class="danger-note">
        此操作不可恢复：将删除你的账号、登录凭证、投递记录、长期记忆、会话消息、知识库文档、面试记录、求职画像、套餐与用量记录。
      </p>
      <el-form label-position="top" @submit.prevent="submitDelete">
        <el-form-item label="请输入「注销账号」确认" required>
          <el-input v-model="deleteConfirm" placeholder="注销账号" />
        </el-form-item>
        <el-form-item label="当前密码" required>
          <el-input
            v-model="deletePassword"
            type="password"
            show-password
            placeholder="输入登录密码复核身份"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="deleteVisible = false">取消</el-button>
        <el-button type="danger" :loading="deleting" @click="submitDelete">确认注销</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.date-range {
  max-width: 280px;
}

/* 统计块：三张并排的小卡 */
.stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.stat {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--surface);
  box-shadow: var(--shadow-card);
}

.stat-label {
  color: var(--text-2);
  font-size: 12.5px;
}

.stat-value {
  color: var(--text);
  font-size: 24px;
  font-weight: 700;
  line-height: 1.15;
  letter-spacing: -0.01em;
}

.stat-value small {
  color: var(--text-3);
  font-size: 13px;
  font-weight: 500;
}

.stat-sub {
  color: var(--text-3);
  font-size: 12px;
  line-height: 1.5;
}

.quota-bar {
  height: 6px;
  margin-top: 2px;
  overflow: hidden;
  border-radius: 3px;
  background: var(--surface-3);
}

.quota-bar span {
  display: block;
  height: 100%;
  border-radius: 3px;
  background: var(--accent);
  transition: width 0.3s ease;
}

.stat-quota.exceeded .quota-bar span {
  background: var(--danger);
}

.scenarios {
  padding: 6px 16px 12px;
}

.table-note {
  margin-top: 12px;
}

.data-list {
  overflow: hidden;
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--surface);
  box-shadow: var(--shadow-card);
}

.plan-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px 32px;
  flex-wrap: wrap;
}

.plan-title-wrap {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.plan-name {
  color: var(--text);
  font-size: 16px;
  font-weight: 700;
}

.plan-features {
  margin: 0;
  padding-left: 18px;
  color: var(--text-2);
  font-size: 13px;
  line-height: 1.8;
}

.redeem-row {
  display: flex;
  gap: 10px;
  margin: 16px 0 8px;
}

.redeem-input {
  max-width: 320px;
}

.data-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 16px 20px;
}

.data-row + .data-row {
  border-top: 1px solid var(--border);
}

.data-copy {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.data-copy strong {
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}

.data-copy span {
  color: var(--text-2);
  font-size: 12.5px;
  line-height: 1.5;
}

@media (max-width: 1080px) {
  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .stat-quota {
    grid-column: span 2;
  }
}

@media (max-width: 640px) {
  .stats {
    grid-template-columns: 1fr;
  }

  .stat-quota {
    grid-column: span 1;
  }

  .date-range {
    max-width: 100%;
    width: 100%;
  }

  .redeem-row {
    flex-wrap: wrap;
  }

  .redeem-input {
    max-width: none;
  }

  .data-row {
    flex-direction: column;
    align-items: flex-start;
  }
}
.danger-note {
  margin: 0 0 14px;
  padding: 10px 12px;
  border-radius: var(--radius-sm, 8px);
  background: color-mix(in srgb, var(--danger, #dc2626) 8%, transparent);
  color: var(--text-2);
  font-size: 13px;
  line-height: 1.7;
}
</style>
