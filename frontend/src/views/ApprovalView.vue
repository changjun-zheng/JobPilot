<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  approveDraft,
  getApproval,
  listApprovals,
  rejectDraft,
  type ApprovalDetail,
  type ApprovalSummary,
} from '@/api/agent'
import { useMediaQuery } from '@/composables/useMediaQuery'

/** 窄屏把表格换成卡片列表：列太多时横向滚动不如一卡一条清楚 */
const isNarrow = useMediaQuery('(max-width: 720px)')

const STATUS_LABEL: Record<string, string> = {
  PENDING: '待审批',
  APPROVED: '已通过',
  PARTIALLY_APPROVED: '部分通过',
  REJECTED: '已拒绝',
}
/** 状态圆点颜色：待审批偏暖、已通过偏绿、其余保持中性 */
const STATUS_TONE: Record<string, 'ok' | 'warn' | ''> = {
  PENDING: 'warn',
  APPROVED: 'ok',
  PARTIALLY_APPROVED: 'ok',
  REJECTED: '',
}
const TOOL_LABEL: Record<string, string> = {
  memory_candidate_create: '长期记忆候选',
  save_jd_analysis_to_kb: 'JD 分析存入知识库',
}

const rows = ref<ApprovalSummary[]>([])
const loading = ref(false)
const detailLoading = ref(false)
const acting = ref(false)
const dialogVisible = ref(false)
const detail = ref<ApprovalDetail>()
const selectedCandidateIds = ref<string[]>([])

function statusLabel(status: string): string {
  return STATUS_LABEL[status] ?? status
}
function toolLabel(toolName: string | null): string {
  return toolName ? (TOOL_LABEL[toolName] ?? toolName) : '—'
}

async function load() {
  loading.value = true
  try {
    rows.value = await listApprovals()
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

async function openDetail(draftId: string) {
  dialogVisible.value = true
  detailLoading.value = true
  detail.value = undefined
  selectedCandidateIds.value = []
  try {
    detail.value = await getApproval(draftId)
    if (detail.value.status === 'PENDING') {
      selectedCandidateIds.value = detail.value.candidates.map((c) => c.candidateId)
    }
  } catch {
    dialogVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

async function approve() {
  const d = detail.value
  if (!d) return
  if (d.candidates.length > 0 && selectedCandidateIds.value.length === 0) {
    ElMessage.warning('请至少勾选一条候选；要全部放弃请点「拒绝」')
    return
  }
  try {
    await ElMessageBox.confirm(
      d.candidates.length > 0
        ? `确认通过选中的 ${selectedCandidateIds.value.length} 条候选？`
        : '确认通过该草稿并执行写入？',
      '审批通过',
      { type: 'warning' },
    )
  } catch {
    return
  }
  acting.value = true
  try {
    const result = await approveDraft(
      d.draftId,
      d.candidates.length > 0 ? selectedCandidateIds.value : undefined,
    )
    ElMessage.success(
      result.writtenMemoryIds?.length
        ? `已通过，写入 ${result.writtenMemoryIds.length} 条记忆`
        : '已通过',
    )
    dialogVisible.value = false
    await load()
  } catch {
    /* 拦截器已提示 */
    await load()
  } finally {
    acting.value = false
  }
}

async function reject() {
  const d = detail.value
  if (!d) return
  try {
    await ElMessageBox.confirm('确认拒绝该草稿？不会产生任何写入副作用。', '拒绝草稿', {
      type: 'warning',
    })
  } catch {
    return
  }
  acting.value = true
  try {
    await rejectDraft(d.draftId)
    ElMessage.success('已拒绝')
    dialogVisible.value = false
    await load()
  } catch {
    /* 拦截器已提示 */
  } finally {
    acting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">审批中心</h1>
        <p class="page-desc">需要你确认的写入操作会集中出现在这里，通过后才会真正执行。</p>
      </div>
      <div class="page-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <p class="strip">写入类操作会先落草稿，经你审批才会执行；重复审批不会重复写入。</p>

    <ul v-if="isNarrow" v-loading="loading" class="cards">
      <li v-for="row in rows" :key="row.draftId" class="card">
        <div class="card-head">
          <span class="card-title">{{ toolLabel(row.toolName) }}</span>
          <span class="status" :class="STATUS_TONE[row.status] ?? ''">{{ statusLabel(row.status) }}</span>
        </div>
        <p class="card-sub mono">{{ row.toolName }}</p>
        <dl class="card-meta">
          <div>
            <dt>创建时间</dt>
            <dd>{{ row.createdAt ?? '—' }}</dd>
          </div>
          <div v-if="row.resultRef">
            <dt>结果引用</dt>
            <dd class="mono">{{ row.resultRef }}</dd>
          </div>
        </dl>
        <div class="card-foot">
          <el-button link type="primary" @click="openDetail(row.draftId)">
            {{ row.status === 'PENDING' ? '去审批' : '查看' }}
          </el-button>
        </div>
      </li>
    </ul>
    <p v-if="isNarrow && !loading && rows.length === 0" class="empty">暂无审批草稿</p>

    <el-table v-if="!isNarrow" v-loading="loading" :data="rows" empty-text="暂无审批草稿">
      <el-table-column label="工具" min-width="200">
        <template #default="{ row }">
          <div class="cell-strong">{{ toolLabel(row.toolName) }}</div>
          <div class="mono">{{ row.toolName }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="130">
        <template #default="{ row }">
          <span class="status" :class="STATUS_TONE[row.status] ?? ''">{{ statusLabel(row.status) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" width="190">
        <template #default="{ row }">
          <span class="num">{{ row.createdAt ?? '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="结果引用" min-width="160">
        <template #default="{ row }">
          <span class="mono">{{ row.resultRef ?? '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="110" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row.draftId as string)">
            {{ row.status === 'PENDING' ? '去审批' : '查看' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" title="审批详情" width="680px">
      <div v-loading="detailLoading" class="detail">
        <template v-if="detail">
          <dl class="kv">
            <dt>草稿</dt>
            <dd class="mono">{{ detail.draftId }}</dd>
            <dt>工具</dt>
            <dd>{{ toolLabel(detail.toolName) }}（{{ detail.toolName }}）</dd>
            <dt>状态</dt>
            <dd>
              <span class="status" :class="STATUS_TONE[detail.status] ?? ''">{{ statusLabel(detail.status) }}</span>
            </dd>
            <template v-if="detail.resultRef">
              <dt>结果引用</dt>
              <dd class="mono">{{ detail.resultRef }}</dd>
            </template>
            <template v-if="detail.writtenMemoryIds.length">
              <dt>已写入记忆</dt>
              <dd>{{ detail.writtenMemoryIds.length }} 条</dd>
            </template>
          </dl>

          <template v-if="detail.candidates.length">
            <div class="section-title">候选内容（可部分勾选，默认全选）</div>
            <el-checkbox-group v-model="selectedCandidateIds" :disabled="detail.status !== 'PENDING'" class="candidates">
              <div v-for="c in detail.candidates" :key="c.candidateId" class="candidate">
                <el-checkbox :value="c.candidateId" />
                <div class="candidate-body">
                  <div class="candidate-head">
                    <span class="candidate-type">{{ c.type }}</span>
                    <span v-if="c.confidence != null" class="muted num">置信度 {{ c.confidence }}</span>
                  </div>
                  <div class="candidate-content">{{ c.content }}</div>
                  <div v-if="c.note" class="muted">{{ c.note }}</div>
                </div>
              </div>
            </el-checkbox-group>
          </template>
          <p v-else-if="detail.status === 'PENDING'" class="note">
            该草稿没有候选清单，审批通过将直接执行写入。
          </p>
        </template>
      </div>
      <template #footer>
        <el-button @click="dialogVisible = false">关闭</el-button>
        <template v-if="detail?.status === 'PENDING'">
          <el-button type="danger" plain :loading="acting" @click="reject">拒绝</el-button>
          <el-button type="primary" :loading="acting" @click="approve">通过并执行</el-button>
        </template>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.detail {
  min-height: 120px;
}

.section-title {
  margin-top: 22px;
}

.candidates {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.candidate {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 10px;
  transition: border-color 0.12s ease;
}

.candidate:hover {
  border-color: var(--accent-border);
}

.candidate :deep(.el-checkbox) {
  height: 22px;
  margin-right: 0;
}

.candidate-body {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.candidate-head {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
}

.candidate-type {
  color: var(--text-2);
  font-family: var(--font-mono);
  font-size: 11.5px;
}

.candidate-content {
  color: var(--text);
  font-size: 13.5px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
