<script setup lang="ts">
import { nextTick, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Aim, Lightning, Notebook, Top } from '@element-plus/icons-vue'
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
const route = useRoute()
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
    // 从「找岗位」带 ?company=<id> 过来时直接勾上这家公司
    const company = typeof route.query.company === 'string' ? route.query.company : ''
    if (company && companies.value.some((c) => c.id === company)) {
      setup.value.companyIds = [company]
    }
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
  <div class="page interview" :class="{ 'is-thread': stage === 'interview' }">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">面试模拟</h1>
        <p v-if="stage !== 'interview'" class="page-desc">
          选好目标岗位与公司，面试官会基于你的简历和面经逐轮追问，结束后生成评估报告。
        </p>
      </div>
      <div v-if="stage === 'report'" class="page-actions">
        <el-button @click="restart">再面一场</el-button>
      </div>
    </div>

    <!-- 设置 -->
    <div v-if="stage === 'setup'" class="setup">
      <div class="panel panel-pad">
        <h2 class="panel-title">开始一场模拟面试</h2>
        <p class="note setup-note">基于你的简历与所选公司的面经提问；选多家会取最高难度、混成一套题。</p>
        <el-form label-position="top" class="form-grid" @submit.prevent="begin">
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
            <el-select v-model="setup.difficultyOverride" class="wfull" placeholder="按公司综合档位">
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
        </el-form>
        <div class="setup-actions">
          <el-button type="primary" :loading="loading" @click="begin">开始面试</el-button>
          <span class="note">面试结束后可把薄弱点经你确认写入长期记忆。</span>
        </div>
      </div>

      <aside class="panel panel-pad setup-aside">
        <h2 class="panel-title">面试怎么进行</h2>
        <ul class="feature-list">
          <li>
            <span class="feature-icon" aria-hidden="true"><el-icon><Notebook /></el-icon></span>
            <div>
              <strong>基础题</strong>
              <span>确认岗位相关的基本功</span>
            </div>
          </li>
          <li>
            <span class="feature-icon" aria-hidden="true"><el-icon><Aim /></el-icon></span>
            <div>
              <strong>项目深挖</strong>
              <span>围绕简历里的项目追问细节</span>
            </div>
          </li>
          <li>
            <span class="feature-icon" aria-hidden="true"><el-icon><Lightning /></el-icon></span>
            <div>
              <strong>压力面</strong>
              <span>连续质疑与反问，考察临场反应</span>
            </div>
          </li>
        </ul>
        <p class="note aside-note">也可以随时提前结束并出报告。</p>
      </aside>
    </div>

    <!-- 面试 -->
    <div v-else-if="stage === 'interview'" class="interview-thread">
      <header class="thread-bar">
        <strong>第 {{ round }} / {{ totalRounds }} 轮 · {{ PHASE_LABEL[phase] ?? phase }}</strong>
        <el-button text :disabled="loading" @click="endEarly">结束并出报告</el-button>
      </header>
      <div class="progress" aria-hidden="true">
        <span :style="{ width: `${Math.min(100, (round / Math.max(1, totalRounds)) * 100)}%` }"></span>
      </div>

      <div ref="threadRef" class="messages">
        <div class="messages-inner exchange">
          <div
            v-for="(m, i) in messages"
            :key="i"
            class="turn"
            :class="m.role === 'CANDIDATE' ? 'user' : 'assistant'"
          >
            <span class="turn-label">{{ m.role === 'CANDIDATE' ? '你' : '面试官' }}</span>
            <div class="bubble">
              <div class="turn-text">{{ m.content }}</div>
            </div>
          </div>
        </div>
      </div>

      <div class="composer-area">
        <div class="composer">
          <el-input
            v-model="answer"
            type="textarea"
            :rows="3"
            resize="none"
            placeholder="输入你的回答…"
            @keydown.enter.exact.prevent="send"
          />
          <div class="composer-foot">
            <span class="composer-hint">Enter 发送 · Shift + Enter 换行</span>
            <el-button type="primary" :loading="loading" @click="send">
              <el-icon v-if="!loading"><Top /></el-icon>
              发送
            </el-button>
          </div>
        </div>
      </div>
    </div>

    <!-- 报告 -->
    <div v-else class="report">
      <section class="panel panel-pad">
        <h2 class="panel-title">评估报告</h2>
        <p class="report-summary">{{ report?.report.summary }}</p>
        <el-table v-if="report?.report.dimensions.length" class="is-plain" :data="report.report.dimensions">
          <el-table-column label="维度" prop="name" width="160" />
          <el-table-column label="点评" prop="comment" />
          <el-table-column label="评分" width="90" align="right">
            <template #default="{ row }">
              <span class="num score">{{ row.score ?? '—' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section class="panel panel-pad">
        <h2 class="panel-title">值得长期记住的弱点</h2>
        <p class="note setup-note">勾选需要写入长期记忆的内容，后续练习会更有针对性。</p>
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
            <el-button type="primary" :loading="loading" :disabled="approved" @click="approve">
              {{ approved ? '已写入' : '写入选中的弱点' }}
            </el-button>
            <span class="note">经你确认后才写入长期记忆。</span>
          </div>
        </template>
        <p v-else class="empty">本次面试没有识别出需要长期记住的弱点</p>
      </section>
    </div>
  </div>
</template>

<style scoped>
/* ── 设置 ─────────────────────────────────────────────── */

.setup {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 20px;
  align-items: start;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
  max-width: 720px;
  margin-top: 18px;
}

.span-2 {
  grid-column: span 2;
}

.wfull {
  width: 100%;
}

.setup-actions {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}

.setup-note {
  margin-top: 6px;
}

/* 顶栏是吸顶的，侧栏吸顶位置要让出顶栏高度 */
.setup-aside {
  position: sticky;
  top: 84px;
}

.aside-note {
  margin-top: 18px;
}

/* ── 面试对话 ─────────────────────────────────────────── */

.page.is-thread {
  height: calc(100vh - 64px);
  padding-bottom: 24px;
}

.interview-thread {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--surface);
  box-shadow: var(--shadow-card);
}

.thread-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 12px 10px 20px;
  border-bottom: 1px solid var(--border);
}

.thread-bar strong {
  font-size: 13.5px;
  font-weight: 600;
}

.progress {
  flex-shrink: 0;
  height: 3px;
  background: var(--surface-3);
}

.progress span {
  display: block;
  height: 100%;
  background: var(--accent);
  transition: width 0.3s ease;
}

.messages {
  flex: 1;
  min-height: 0;
  padding: 24px;
  overflow-y: auto;
}

.messages-inner {
  width: 100%;
  max-width: 820px;
  margin: 0 auto;
}

.composer-area {
  flex-shrink: 0;
  padding: 8px 24px 18px;
  border-top: 1px solid var(--border);
}

.composer-area .composer {
  max-width: 820px;
  margin: 0 auto;
}

/* ── 报告 ─────────────────────────────────────────────── */

.report {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.report-summary {
  max-width: 76ch;
  margin: 12px 0 16px;
  padding: 12px 16px;
  border-left: 3px solid var(--accent);
  border-radius: 0 var(--radius) var(--radius) 0;
  background: var(--accent-soft);
  color: var(--text);
  font-size: 14px;
  line-height: 1.8;
}

.score {
  color: var(--text);
  font-weight: 600;
}

.weak-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 14px;
}

.weak {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 4px 12px;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 10px;
  transition: border-color 0.12s ease;
}

.weak:hover {
  border-color: var(--accent-border);
}

.weak :deep(.el-checkbox) {
  height: auto;
  margin-right: 0;
  white-space: normal;
}

.weak :deep(.el-checkbox__label) {
  color: var(--text);
  line-height: 1.65;
}

.weak-note {
  flex-basis: 100%;
  padding-left: 24px;
  color: var(--text-3);
  font-size: 12px;
}

.weak-actions {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  margin-top: 14px;
}

/* ── 窄屏 ─────────────────────────────────────────────── */

@media (max-width: 1080px) {
  .setup {
    grid-template-columns: 1fr;
  }

  .setup-aside {
    position: static;
  }
}

@media (max-width: 1000px) {
  .page.is-thread {
    height: auto;
    padding-bottom: 0;
  }

  .interview-thread {
    min-height: calc(100vh - 56px);
    overflow: visible;
    border: none;
    border-radius: 0;
    box-shadow: none;
  }

  .messages {
    padding: 18px 0;
    overflow: visible;
  }

  .composer-area {
    position: sticky;
    bottom: 0;
    padding: 10px 0 14px;
    background: var(--surface);
  }
}

@media (max-width: 720px) {
  .form-grid {
    grid-template-columns: 1fr;
  }

  .span-2 {
    grid-column: span 1;
  }
}
</style>
