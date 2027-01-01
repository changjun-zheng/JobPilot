<script setup lang="ts">
import { nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Promotion } from '@element-plus/icons-vue'
import { approveDraft } from '@/api/agent'
import {
  answerInterview,
  finishInterview,
  getReport,
  startInterview,
  type InterviewMessage,
  type ReportResult,
} from '@/api/interview'
import { listCompanies, listPositions, type PlatformCompany, type PlatformPosition } from '@/api/catalog'

type Stage = 'setup' | 'interview' | 'report'

const stage = ref<Stage>('setup')
const loading = ref(false)

// ── 设置 ──────────────────────────────────────────────
// 目标公司来自平台目录（可多选）：选中多家 = 把这几家的面经混成一套题，难度取其中最高档。
const setup = ref({ position: '', companyIds: [] as string[], difficultyOverride: '' })
const positions = ref<PlatformPosition[]>([])
const companies = ref<PlatformCompany[]>([])
const TIER_LABEL: Record<string, string> = {
  BIG_TECH: '大厂/困难',
  MID_TECH: '中厂/中等',
  STARTUP: '初创/简单',
}
const DIFFICULTIES = [
  { value: '', label: '按公司综合档位' },
  { value: 'EASY', label: '简单' },
  { value: 'MEDIUM', label: '中等' },
  { value: 'HARD', label: '困难' },
]
const PHASE_LABEL: Record<string, string> = {
  BASIC: '基础题',
  PROJECT_DEEP_DIVE: '项目深挖',
  PRESSURE: '压力面',
}

onMounted(async () => {
  try {
    positions.value = await listPositions()
    await loadCompanies()
  } catch {
    /* 拦截器已提示 */
  }
})

async function loadCompanies() {
  try {
    companies.value = await listCompanies(
      setup.value.position ? { position: setup.value.position } : {},
    )
  } catch {
    companies.value = []
  }
}

// ── 面试 ──────────────────────────────────────────────
const sessionId = ref('')
const messages = ref<InterviewMessage[]>([])
const round = ref(1)
const totalRounds = ref(3)
const phase = ref('BASIC')
const answer = ref('')
const threadRef = ref<HTMLElement>()

// ── 报告 ──────────────────────────────────────────────
const report = ref<ReportResult | null>(null)
const selected = ref<string[]>([])
const approved = ref(false)

async function scrollToBottom() {
  await nextTick()
  const el = threadRef.value
  if (el) {
    el.scrollTop = el.scrollHeight
  }
}

async function begin() {
  if (setup.value.companyIds.length === 0) {
    ElMessage.warning('请至少选择一家公司')
    return
  }
  loading.value = true
  try {
    const r = await startInterview({
      companyIds: setup.value.companyIds,
      position: setup.value.position || undefined,
      difficultyOverride: setup.value.difficultyOverride || undefined,
    })
    sessionId.value = r.sessionId
    round.value = r.round
    totalRounds.value = r.totalRounds
    phase.value = r.phase
    messages.value = [{ role: 'INTERVIEWER', phase: r.phase, round: r.round, content: r.question ?? '' }]
    stage.value = 'interview'
    await scrollToBottom()
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

async function send() {
  const text = answer.value.trim()
  if (!text || loading.value) return
  messages.value.push({ role: 'CANDIDATE', phase: phase.value, round: round.value, content: text })
  answer.value = ''
  loading.value = true
  await scrollToBottom()
  try {
    const r = await answerInterview(sessionId.value, text)
    if (r.finished) {
      await loadReport()
    } else {
      round.value = r.round
      phase.value = r.phase
      messages.value.push({ role: 'INTERVIEWER', phase: r.phase, round: r.round, content: r.question ?? '' })
      await scrollToBottom()
    }
  } catch {
    /* 提示 */
  } finally {
    loading.value = false
  }
}

async function endEarly() {
  try {
    await ElMessageBox.confirm('提前结束并生成评估报告？', '结束面试', { type: 'warning' })
  } catch {
    return
  }
  loading.value = true
  try {
    await finishInterview(sessionId.value)
    await loadReport()
  } catch {
    /* 提示 */
  } finally {
    loading.value = false
  }
}

async function loadReport() {
  const r = await getReport(sessionId.value)
  report.value = r
  selected.value = r.candidateIds.slice() // 默认全选
  stage.value = 'report'
}

async function approve() {
  if (!report.value?.draftId) return
  if (selected.value.length === 0) {
    ElMessage.warning('请至少选择一条弱点')
    return
  }
  loading.value = true
  try {
    await approveDraft(report.value.draftId, selected.value)
    approved.value = true
    ElMessage.success('已写入选中的弱点到长期记忆')
  } catch {
    /* 提示 */
  } finally {
    loading.value = false
  }
}

function restart() {
  stage.value = 'setup'
  messages.value = []
  report.value = null
  sessionId.value = ''
  selected.value = []
  approved.value = false
}
</script>

<template>
  <div class="interview page-shell">
    <div class="page-head">
      <div class="page-head-main">
        <div class="page-eyebrow">MOCK INTERVIEW</div>
        <h1 class="page-title">面试模拟</h1>
        <p class="page-desc">选好目标岗位与公司，让 AI 面试官基于你的简历和面经逐轮追问，结束后生成评估报告。</p>
      </div>
    </div>

    <!-- 设置 -->
    <el-card v-if="stage === 'setup'" class="panel-card setup-card">
      <div class="setup-banner">
        <span class="setup-icon">🎙️</span>
        <div class="setup-copy">
          <h2>开始一场模拟面试</h2>
          <p>基于你的简历与这些公司的面经提问；选多家会取最高难度、混成一套题。</p>
        </div>
        <span class="setup-badge"><i aria-hidden="true"></i>AI 面试官就绪</span>
      </div>

      <el-form label-position="top" class="setup-form" @submit.prevent="begin">
        <div class="setup-grid">
          <el-form-item label="目标岗位">
            <el-select
              v-model="setup.position"
              class="wfull"
              clearable
              placeholder="全部岗位"
              @change="loadCompanies"
            >
              <el-option v-for="p in positions" :key="p.id" :value="p.name" :label="p.name" />
            </el-select>
          </el-form-item>
          <el-form-item label="难度">
            <el-select v-model="setup.difficultyOverride" class="wfull">
              <el-option v-for="d in DIFFICULTIES" :key="d.value" :value="d.value" :label="d.label" />
            </el-select>
          </el-form-item>
          <el-form-item label="目标公司" required class="span-2">
            <el-select
              v-model="setup.companyIds"
              class="wfull"
              multiple
              filterable
              placeholder="选择一家或多家公司（多家 = 混成一套题）"
            >
              <el-option
                v-for="c in companies"
                :key="c.id"
                :value="c.id"
                :label="`${c.name}（${TIER_LABEL[c.tier] ?? c.tier}）`"
              />
            </el-select>
          </el-form-item>
        </div>
        <div class="setup-actions">
          <el-button type="primary" size="large" :loading="loading" @click="begin">开始面试</el-button>
          <span class="hint">面试结束后可把薄弱点经你确认写入长期记忆（HITL）。</span>
        </div>
      </el-form>
    </el-card>

    <!-- 面试 -->
    <div v-else-if="stage === 'interview'" class="thread-wrap">
      <div class="thread-head">
        <div class="thread-status">
          <span class="status-icon">🎙️</span>
          <div>
            <strong>第 {{ round }}/{{ totalRounds }} 轮 · {{ PHASE_LABEL[phase] ?? phase }}</strong>
            <span>AI 面试官正在追问，尽量结合项目细节回答</span>
          </div>
        </div>
        <el-button text type="warning" :disabled="loading" @click="endEarly">结束并出报告</el-button>
      </div>
      <div class="progress-track" aria-hidden="true">
        <span :style="{ width: `${Math.min(100, (round / Math.max(1, totalRounds)) * 100)}%` }"></span>
      </div>

      <div ref="threadRef" class="messages">
        <div v-for="(m, i) in messages" :key="i" class="msg" :class="m.role.toLowerCase()">
          <div class="msg-avatar">{{ m.role === 'CANDIDATE' ? '我' : 'AI' }}</div>
          <div class="msg-body">
            <div class="msg-role">{{ m.role === 'CANDIDATE' ? '我的回答' : '面试官' }}</div>
            <div class="bubble">{{ m.content }}</div>
          </div>
        </div>
      </div>

      <div class="composer">
        <el-input
          v-model="answer"
          type="textarea"
          :rows="3"
          resize="none"
          placeholder="输入你的回答…（Enter 发送，Shift+Enter 换行）"
          @keydown.enter.exact.prevent="send"
        />
        <el-button type="primary" :icon="Promotion" :loading="loading" class="send-btn" @click="send">
          发送
        </el-button>
      </div>
    </div>

    <!-- 报告 -->
    <div v-else class="report-wrap">
      <el-card class="panel-card">
        <div class="report-title">
          <span class="report-icon">📊</span>
          <div>
            <h2>评估报告</h2>
            <p>来自 AI 面试官的整体表现总结</p>
          </div>
        </div>
        <p class="summary">{{ report?.report.summary }}</p>
        <el-table v-if="report?.report.dimensions.length" :data="report.report.dimensions" border>
          <el-table-column label="维度" prop="name" width="150" />
          <el-table-column label="点评" prop="comment" />
          <el-table-column label="评分" width="90" align="center">
            <template #default="{ row }">
              <span class="score">{{ row.score ?? '—' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card class="panel-card">
        <div class="report-title">
          <span class="report-icon warn">🧠</span>
          <div>
            <h2>值得长期记住的弱点</h2>
            <p>勾选需要写入长期记忆的内容，后续练习会更有针对性</p>
          </div>
        </div>
        <template v-if="report && report.candidateIds.length">
          <el-checkbox-group v-model="selected" class="weak-list">
            <div v-for="(w, i) in report.report.weaknesses" :key="i" class="weak">
              <el-checkbox :value="report.candidateIds[i]" :disabled="approved">
                {{ w.content }}
              </el-checkbox>
              <span v-if="w.note" class="weak-note">{{ w.note }}</span>
            </div>
          </el-checkbox-group>
          <div class="weak-actions">
            <el-button
              type="primary"
              class="approve-btn"
              :loading="loading"
              :disabled="approved"
              @click="approve"
            >
              {{ approved ? '已写入' : '写入选中的弱点' }}
            </el-button>
            <span class="hint">经你确认后才写入长期记忆（HITL）。</span>
          </div>
        </template>
        <el-empty v-else description="本次面试没有识别出需要长期记住的弱点" :image-size="60" />
      </el-card>

      <div>
        <el-button @click="restart">再面一场</el-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
/* ── 设置 ─────────────────────────────────────────────── */
.setup-card :deep(.el-card__body) {
  padding: 0;
}

.setup-banner {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 24px 26px;
  border-bottom: 1px solid #eef2f7;
  background:
    radial-gradient(420px 200px at 92% 0%, rgba(191, 219, 254, 0.55), transparent 70%),
    linear-gradient(120deg, #f8fbff 0%, #ffffff 62%);
}

.setup-icon {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  flex-shrink: 0;
  border-radius: 14px;
  background: linear-gradient(145deg, #2563eb, #4f46e5);
  font-size: 22px;
  box-shadow: 0 12px 22px -12px rgba(37, 99, 235, 0.65), inset 0 1px 0 rgba(255, 255, 255, 0.25);
}

.setup-copy {
  flex: 1;
  min-width: 0;
}

.setup-copy h2 {
  margin: 0;
  color: #0f172a;
  font-size: 19px;
  font-weight: 800;
  letter-spacing: -0.025em;
}

.setup-copy p {
  margin: 5px 0 0;
  color: #64748b;
  font-size: 13px;
  line-height: 1.6;
}

.setup-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
  padding: 5px 11px;
  border: 1px solid #d1fae5;
  border-radius: 999px;
  background: #ecfdf5;
  color: #047857;
  font-size: 11.5px;
  font-weight: 600;
}

.setup-badge i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #10b981;
  box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.14);
}

.setup-form {
  padding: 22px 26px 24px;
}

.setup-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
  max-width: 760px;
}

.span-2 {
  grid-column: span 2;
}

.setup-form :deep(.el-form-item) {
  margin-bottom: 18px;
}

.setup-form :deep(.el-form-item__label) {
  margin-bottom: 6px;
}

.wfull {
  width: 100%;
}

.setup-actions {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  max-width: 760px;
}

.hint {
  color: #94a3b8;
  font-size: 12px;
  line-height: 1.55;
}

/* ── 面试对话 ─────────────────────────────────────────── */
.thread-wrap {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border: 1px solid rgba(226, 232, 240, 0.88);
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.95);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03), 0 18px 44px -28px rgba(30, 64, 175, 0.25);
}

.thread-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 20px;
  border-bottom: 1px solid #eef2f7;
}

.thread-status {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.status-icon {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  flex-shrink: 0;
  border-radius: 12px;
  background: linear-gradient(145deg, #2563eb, #4f46e5);
  font-size: 17px;
}

.thread-status strong {
  display: block;
  color: #0f172a;
  font-size: 14px;
  font-weight: 700;
}

.thread-status span:last-child {
  display: block;
  margin-top: 2px;
  color: #64748b;
  font-size: 11.5px;
}

.progress-track {
  height: 3px;
  flex-shrink: 0;
  background: #eef2f7;
}

.progress-track span {
  display: block;
  height: 100%;
  border-radius: 0 3px 3px 0;
  background: linear-gradient(90deg, #2563eb, #38bdf8);
  transition: width 0.3s ease;
}

.messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 24px 28px;
  background: linear-gradient(180deg, #fbfdff 0%, #ffffff 22%);
}

.msg {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  margin-bottom: 20px;
}

.msg.candidate {
  flex-direction: row-reverse;
}

.msg-avatar {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  flex-shrink: 0;
  border-radius: 11px;
  font-size: 12px;
  font-weight: 700;
}

.msg.interviewer .msg-avatar {
  background: linear-gradient(145deg, #0f172a, #1e3a8a);
  color: #bfdbfe;
}

.msg.candidate .msg-avatar {
  background: linear-gradient(145deg, #2563eb, #4f46e5);
  color: #fff;
}

.msg-body {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  min-width: 0;
  max-width: min(78%, 720px);
}

.msg.candidate .msg-body {
  align-items: flex-end;
}

.msg-role {
  margin-bottom: 5px;
  color: #94a3b8;
  font-size: 11px;
  font-weight: 600;
}

.bubble {
  padding: 12px 15px;
  border-radius: 16px;
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.72;
  font-size: 14px;
}

.msg.interviewer .bubble {
  border: 1px solid #e8eef7;
  border-top-left-radius: 5px;
  background: #fff;
  color: #1e293b;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03), 0 10px 24px -22px rgba(15, 23, 42, 0.35);
}

.msg.candidate .bubble {
  border-top-right-radius: 5px;
  background: linear-gradient(135deg, #2563eb, #4f46e5);
  color: #fff;
  box-shadow: 0 10px 20px -14px rgba(37, 99, 235, 0.75);
}

.composer {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  flex-shrink: 0;
  margin: 0 20px 16px;
  padding: 8px 8px 8px 10px;
  border: 1px solid #dbe4f0;
  border-radius: 18px;
  background: #f8fafc;
  transition: border-color 0.16s ease, box-shadow 0.16s ease, background 0.16s ease;
}

.composer:focus-within {
  border-color: #93c5fd;
  background: #fff;
  box-shadow: 0 0 0 4px rgba(37, 99, 235, 0.09);
}

.composer :deep(.el-textarea__inner) {
  min-height: 72px !important;
  padding: 9px 10px;
  border: none;
  background: transparent;
  box-shadow: none;
  font-size: 14px;
  line-height: 1.6;
}

.composer :deep(.el-textarea__inner:focus) {
  box-shadow: none;
}

.send-btn {
  height: 44px;
  padding: 0 18px;
  border-radius: 12px;
  flex-shrink: 0;
}

/* ── 报告 ─────────────────────────────────────────────── */
.report-wrap {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding-bottom: 6px;
}

.report-title {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}

.report-icon {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  border-radius: 12px;
  background: #eff6ff;
  font-size: 18px;
}

.report-icon.warn {
  background: #fffbeb;
}

.report-title h2 {
  margin: 0;
  color: #0f172a;
  font-size: 16px;
  font-weight: 800;
  letter-spacing: -0.02em;
}

.report-title p {
  margin: 3px 0 0;
  color: #64748b;
  font-size: 12px;
}

.summary {
  margin: 0 0 14px;
  padding: 14px 16px;
  border: 1px solid #e8eef6;
  border-radius: 12px;
  background: #f8fafc;
  color: #334155;
  font-size: 13.5px;
  line-height: 1.8;
}

.score {
  display: inline-block;
  min-width: 32px;
  padding: 2px 8px;
  border-radius: 999px;
  background: #eff6ff;
  color: #1d4ed8;
  font-weight: 800;
  text-align: center;
}

.weak-list {
  display: block;
}

.weak {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 8px;
  padding: 11px 12px;
  border: 1px solid #e8eef6;
  border-radius: 12px;
  background: #fff;
}

.weak-note {
  color: #94a3b8;
  font-size: 12px;
}

.weak-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 14px;
}

.approve-btn {
  margin-top: 0;
}

@media (max-width: 720px) {
  .setup-banner {
    flex-wrap: wrap;
    padding: 18px;
  }
  .setup-badge {
    display: none;
  }
  .setup-form {
    padding: 18px;
  }
  .setup-grid {
    grid-template-columns: 1fr;
  }
  .span-2 {
    grid-column: span 1;
  }
  .messages {
    padding: 18px 14px;
  }
  .msg-body {
    max-width: 86%;
  }
  .composer {
    margin: 0 12px 12px;
  }
}
</style>
