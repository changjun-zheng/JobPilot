<script setup lang="ts">
import { onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Upload } from '@element-plus/icons-vue'
import {
  createDocument,
  deleteDocument,
  listDocuments,
  reindexDocument,
  type KbDocument,
} from '@/api/knowledge'
import { useMediaQuery } from '@/composables/useMediaQuery'

/** 窄屏把表格换成卡片列表：列太多时横向滚动不如一卡一条清楚 */
const isNarrow = useMediaQuery('(max-width: 720px)')

const docs = ref<KbDocument[]>([])
const loading = ref(false)
const statusFilter = ref('')

const STATUS_LABEL: Record<string, string> = {
  READY: '已就绪',
  PROCESSING: '索引中',
  PENDING: '待索引',
  FAILED: '失败',
}
/** 状态圆点颜色：索引完成偏绿、失败偏红、索引中偏蓝、排队中保持中性 */
const STATUS_TONE: Record<string, 'ok' | 'accent' | 'danger' | ''> = {
  READY: 'ok',
  PROCESSING: 'accent',
  PENDING: '',
  FAILED: 'danger',
}
const STATUS_OPTIONS = [
  { value: '', label: '全部状态' },
  { value: 'READY', label: '已就绪' },
  { value: 'PROCESSING', label: '索引中' },
  { value: 'PENDING', label: '待索引' },
  { value: 'FAILED', label: '失败' },
]
const DOC_TYPE_LABEL: Record<string, string> = {
  MARKDOWN: 'Markdown',
  PLAIN_TEXT: '纯文本',
  INTERVIEW: '面经',
}

function fmtTime(value: string | null): string {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'
}

// 索引是异步的（PENDING/PROCESSING），只在有进行中的文档时才轮询，避免无谓请求
let pollTimer: ReturnType<typeof setTimeout> | undefined
function clearPoll() {
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = undefined
  }
}
function schedulePoll() {
  clearPoll()
  if (docs.value.some((d) => d.status === 'PENDING' || d.status === 'PROCESSING')) {
    pollTimer = setTimeout(() => load(false), 2500)
  }
}

async function load(showLoading = true) {
  if (showLoading) loading.value = true
  try {
    docs.value = await listDocuments({ status: statusFilter.value || undefined, limit: 100 })
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
    schedulePoll()
  }
}

onMounted(load)
onUnmounted(clearPoll)

// ── 导入 ──────────────────────────────────────────────
const importVisible = ref(false)
const importing = ref(false)
const importRef = ref<FormInstance>()
const importForm = reactive({ name: '', docType: '', tags: '', content: '' })
const importRules: FormRules = {
  name: [{ required: true, message: '请输入文档名', trigger: 'blur' }],
  content: [{ required: true, message: '请输入或粘贴正文', trigger: 'blur' }],
}

function openImport() {
  importVisible.value = true
}

async function submitImport() {
  const form = importRef.value
  if (!form) return
  const valid = await form.validate().catch(() => false)
  if (!valid) return

  importing.value = true
  try {
    await createDocument({
      name: importForm.name,
      content: importForm.content,
      docType: importForm.docType || undefined,
      tags: importForm.tags || undefined,
    })
    ElMessage.success('已提交导入，正在后台索引')
    importVisible.value = false
    Object.assign(importForm, { name: '', docType: '', tags: '', content: '' })
    await load()
  } catch {
    /* 拦截器已提示 */
  } finally {
    importing.value = false
  }
}

/** el-table 插槽的 row 是宽松类型，窄化到 KbDocument */
const rowAsDoc = (row: unknown) => row as KbDocument

async function reindex(row: KbDocument) {
  try {
    await reindexDocument(row.id)
    ElMessage.success('已重置为待索引')
    await load()
  } catch {
    /* 拦截器已提示 */
  }
}

async function remove(row: KbDocument) {
  try {
    await ElMessageBox.confirm(
      `删除文档「${row.name}」及其全部 Chunk 与向量？此操作不可恢复。`,
      '删除文档',
      { type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await deleteDocument(row.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    /* 拦截器已提示（如向量库不可用导致删除失败） */
  }
}
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">知识库</h1>
        <p class="page-desc">把简历、JD 与面经导入这里，Agent 会在问答、匹配与面试中按需检索。</p>
      </div>
      <div class="page-actions">
        <el-select v-model="statusFilter" class="status-filter" placeholder="全部状态" @change="load()">
          <el-option
            v-for="opt in STATUS_OPTIONS"
            :key="opt.value"
            :value="opt.value"
            :label="opt.label"
          />
        </el-select>
        <el-button :loading="loading" @click="load()">刷新</el-button>
        <el-button type="primary" @click="openImport">
          <el-icon><Upload /></el-icon>
          导入文档
        </el-button>
      </div>
    </div>

    <ul v-if="isNarrow" v-loading="loading" class="cards">
      <li v-for="doc in docs" :key="doc.id" class="card">
        <div class="card-head">
          <span class="card-title">{{ doc.name }}</span>
          <span class="status" :class="STATUS_TONE[doc.status] ?? ''">
            {{ STATUS_LABEL[doc.status] ?? doc.status }}
          </span>
        </div>
        <dl class="card-meta">
          <div>
            <dt>类型</dt>
            <dd>{{ DOC_TYPE_LABEL[doc.docType] ?? doc.docType }}</dd>
          </div>
          <div>
            <dt>片段数</dt>
            <dd>{{ doc.chunkCount ?? '—' }}</dd>
          </div>
          <div>
            <dt>导入时间</dt>
            <dd>{{ fmtTime(doc.createdAt) }}</dd>
          </div>
          <div v-if="doc.status === 'FAILED'">
            <dt>失败原因</dt>
            <dd class="fail-text">{{ doc.errorMessage || '—' }}</dd>
          </div>
        </dl>
        <div class="card-foot">
          <el-button
            link
            type="primary"
            :disabled="doc.status === 'PENDING' || doc.status === 'PROCESSING'"
            @click="reindex(doc)"
          >
            重建
          </el-button>
          <el-button link type="danger" @click="remove(doc)">删除</el-button>
        </div>
      </li>
    </ul>
    <p v-if="isNarrow && !loading && docs.length === 0" class="empty">
      还没有文档，点右上角「导入文档」粘贴一份简历或 JD
    </p>

    <el-table
      v-if="!isNarrow"
      v-loading="loading"
      :data="docs"
      empty-text="还没有文档，点右上角「导入文档」粘贴一份简历或 JD"
    >
      <el-table-column label="名称" min-width="190" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="cell-strong">{{ row.name }}</span>
        </template>
      </el-table-column>
      <el-table-column label="类型" width="110">
        <template #default="{ row }">{{ DOC_TYPE_LABEL[row.docType] ?? row.docType }}</template>
      </el-table-column>
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <span class="status" :class="STATUS_TONE[row.status] ?? ''">
            {{ STATUS_LABEL[row.status] ?? row.status }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="片段数" width="90" align="right">
        <template #default="{ row }">
          <span class="num">{{ row.chunkCount ?? '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="导入时间" width="180">
        <template #default="{ row }">
          <span class="num">{{ fmtTime(row.createdAt) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="失败原因" min-width="160" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.status === 'FAILED'" class="fail-text">{{ row.errorMessage || '—' }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <div class="row-actions">
            <el-button
              link
              type="primary"
              :disabled="row.status === 'PENDING' || row.status === 'PROCESSING'"
              @click="reindex(rowAsDoc(row))"
            >
              重建
            </el-button>
            <el-button link type="danger" @click="remove(rowAsDoc(row))">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="importVisible" title="导入文档" width="560px">
      <el-form ref="importRef" :model="importForm" :rules="importRules" label-position="top">
        <el-form-item label="文档名" prop="name">
          <el-input v-model="importForm.name" placeholder="如：我的简历.md（.md/.markdown 会按 Markdown 切分）" />
        </el-form-item>
        <el-form-item label="类型">
          <el-radio-group v-model="importForm.docType">
            <el-radio value="">按文件名自动判断</el-radio>
            <el-radio value="MARKDOWN">Markdown</el-radio>
            <el-radio value="PLAIN_TEXT">纯文本</el-radio>
            <el-radio value="INTERVIEW">面经</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="标签（可选）">
          <el-input v-model="importForm.tags" placeholder="如：简历,面经" />
        </el-form-item>
        <el-form-item label="正文" prop="content">
          <el-input v-model="importForm.content" type="textarea" :rows="10" resize="none" placeholder="粘贴文档正文…" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="importVisible = false">取消</el-button>
        <el-button type="primary" :loading="importing" @click="submitImport">提交导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.status-filter {
  width: 132px;
}

.fail-text {
  color: var(--danger);
  font-size: 12.5px;
}

:deep(.el-radio-group) {
  flex-wrap: wrap;
  row-gap: 6px;
}
</style>
