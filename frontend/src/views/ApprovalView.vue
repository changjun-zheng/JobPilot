<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  approveDraft,
  getApproval,
  listApprovals,
  rejectDraft,
  type ApprovalDetail,
  type ApprovalSummary,
} from '@/api/agent'

const STATUS_LABEL: Record<string, string> = {
  PENDING: '待审批',
  APPROVED: '已通过',
  PARTIALLY_APPROVED: '部分通过',
  REJECTED: '已拒绝',
}
const STATUS_TAG: Record<string, 'warning' | 'success' | 'info' | 'danger'> = {
  PENDING: 'warning',
  APPROVED: 'success',
  PARTIALLY_APPROVED: 'success',
  REJECTED: 'info',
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
  <div class="approvals page-shell">
    <div class="page-head">
      <div class="page-head-main">
        <div class="page-eyebrow">HUMAN IN THE LOOP</div>
        <h1 class="page-title">审批中心</h1>
        <p class="page-desc">需要你确认的写入操作会集中出现在这里，通过后才会真正执行。</p>
      </div>
      <div class="page-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <el-card class="panel-card">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="Agent 的写入类操作会先落草稿，必须经你审批才会执行；重复审批幂等，不会重复写入。"
        class="tip"
      />

      <el-table v-loading="loading" :data="rows" border empty-text="暂无审批草稿">
        <el-table-column label="工具" min-width="190">
          <template #default="{ row }">
            <div class="tool-name">{{ toolLabel(row.toolName) }}</div>
            <div class="mono">{{ row.toolName }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="STATUS_TAG[row.status] ?? 'info'">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="190">
          <template #default="{ row }">{{ row.createdAt ?? '—' }}</template>
        </el-table-column>
        <el-table-column label="结果引用" min-width="160">
          <template #default="{ row }">
            <span class="mono">{{ row.resultRef ?? '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openDetail(row.draftId as string)">
              {{ row.status === 'PENDING' ? '去审批' : '查看' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" title="审批详情" width="680px">
      <div v-loading="detailLoading" class="detail">
        <template v-if="detail">
          <div class="detail-meta">
            <div class="meta-row">
              <span class="meta-label">草稿</span>
              <span class="mono">{{ detail.draftId }}</span>
            </div>
            <div class="meta-row">
              <span class="meta-label">工具</span>
              <span>{{ toolLabel(detail.toolName) }}（{{ detail.toolName }}）</span>
            </div>
            <div class="meta-row">
              <span class="meta-label">状态</span>
              <el-tag :type="STATUS_TAG[detail.status] ?? 'info'" size="small">{{ statusLabel(detail.status) }}</el-tag>
            </div>
            <div v-if="detail.resultRef" class="meta-row">
              <span class="meta-label">结果引用</span>
              <span class="mono">{{ detail.resultRef }}</span>
            </div>
            <div v-if="detail.writtenMemoryIds.length" class="meta-row">
              <span class="meta-label">已写入记忆</span>
              <span>{{ detail.writtenMemoryIds.length }} 条</span>
            </div>
          </div>

          <template v-if="detail.candidates.length">
            <div class="section-title">候选内容（可部分勾选，默认全选）</div>
            <el-checkbox-group v-model="selectedCandidateIds" :disabled="detail.status !== 'PENDING'">
              <div v-for="c in detail.candidates" :key="c.candidateId" class="candidate">
                <el-checkbox :value="c.candidateId" />
                <div class="candidate-body">
                  <div class="candidate-head">
                    <el-tag size="small">{{ c.type }}</el-tag>
                    <span v-if="c.confidence != null" class="muted">置信度 {{ c.confidence }}</span>
                  </div>
                  <div class="candidate-content">{{ c.content }}</div>
                  <div v-if="c.note" class="muted">{{ c.note }}</div>
                </div>
              </div>
            </el-checkbox-group>
          </template>
          <el-empty
            v-else-if="detail.status === 'PENDING'"
            description="该草稿没有候选清单，审批通过将直接执行写入"
            :image-size="60"
          />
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
.tip {
  margin-bottom: 16px;
}
.tool-name {
  color: #0f172a;
  font-weight: 600;
}
.mono {
  color: #64748b;
  font-family: Consolas, monospace;
  font-size: 12px;
  word-break: break-all;
}
.detail {
  min-height: 120px;
}
.detail-meta {
  display: grid;
  gap: 8px;
  padding: 14px 16px;
  border: 1px solid #e8eef6;
  border-radius: 12px;
  background: #f8fafc;
}
.meta-row {
  display: flex;
  gap: 10px;
  align-items: center;
  color: #334155;
  font-size: 13px;
}
.meta-label {
  width: 72px;
  flex-shrink: 0;
  color: #94a3b8;
  font-weight: 600;
}
.section-title {
  margin: 18px 0 10px;
  color: #0f172a;
  font-size: 14px;
  font-weight: 700;
}
.candidate {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin-bottom: 9px;
  padding: 12px 13px;
  border: 1px solid #e8eef6;
  border-radius: 12px;
  background: #fff;
  transition: border-color 0.16s ease, box-shadow 0.16s ease;
}
.candidate:hover {
  border-color: #bfdbfe;
  box-shadow: 0 8px 20px -18px rgba(37, 99, 235, 0.4);
}
.candidate-body {
  flex: 1;
  min-width: 0;
}
.candidate-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 5px;
}
.candidate-content {
  color: #1e293b;
  font-size: 14px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}
.muted {
  color: #64748b;
  font-size: 12px;
}
</style>
