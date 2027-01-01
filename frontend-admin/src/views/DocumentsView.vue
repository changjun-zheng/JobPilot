<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as adminApi from '@/api/admin'
import { useMediaQuery } from '@/composables/useMediaQuery'

const isNarrow = useMediaQuery('(max-width: 720px)')
const loading = ref(false)
const documents = ref<adminApi.AdminDocument[]>([])
const companies = ref<adminApi.AdminCompany[]>([])

const filters = reactive({ status: '', companyId: '' })

const dialogVisible = ref(false)
const submitting = ref(false)
const form = reactive({
  name: '',
  docType: 'INTERVIEW',
  companyId: '',
  tags: '',
  sourceNote: '',
  content: '',
})

const DOC_TYPES = [
  { value: 'INTERVIEW', label: '面经' },
  { value: 'MARKDOWN', label: 'Markdown' },
  { value: 'PLAIN_TEXT', label: '纯文本' },
]

const STATUS_LABEL: Record<string, string> = {
  PENDING: '待索引',
  PROCESSING: '索引中',
  READY: '就绪',
  FAILED: '失败',
  ARCHIVED: '已下架',
}
/** 状态圆点颜色：索引完成偏绿、失败偏红、索引中偏蓝、其余保持中性 */
const STATUS_TONE: Record<string, 'ok' | 'accent' | 'danger' | ''> = {
  PENDING: '',
  PROCESSING: 'accent',
  READY: 'ok',
  FAILED: 'danger',
  ARCHIVED: '',
}

// 只有在架公司能挂面经（后端同样校验）
const activeCompanies = ref<adminApi.AdminCompany[]>([])

async function load() {
  loading.value = true
  try {
    const [docs, cs] = await Promise.all([
      adminApi.listDocuments({
        status: filters.status || undefined,
        companyId: filters.companyId || undefined,
      }),
      adminApi.listCompanies(),
    ])
    documents.value = docs
    companies.value = cs
    activeCompanies.value = cs.filter((c) => c.status === 'ACTIVE')
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

onMounted(load)

function openImport() {
  Object.assign(form, {
    name: '',
    docType: 'INTERVIEW',
    companyId: '',
    tags: '',
    sourceNote: '',
    content: '',
  })
  dialogVisible.value = true
}

const companyName = (id: string | null) =>
  id ? (companies.value.find((c) => c.id === id)?.name ?? id) : '—'

const docTypeLabel = (docType: string) =>
  DOC_TYPES.find((t) => t.value === docType)?.label ?? docType

/** el-table 插槽的 row 是宽松类型，窄化到 AdminDocument */
const rowAsDoc = (row: unknown) => row as adminApi.AdminDocument

async function submit() {
  if (!form.name.trim()) {
    ElMessage.warning('请输入文档名')
    return
  }
  if (!form.sourceNote.trim()) {
    ElMessage.warning('请填写来源/授权备注（合规必填）')
    return
  }
  if (!form.content.trim()) {
    ElMessage.warning('请输入面经正文')
    return
  }
  submitting.value = true
  try {
    const doc = await adminApi.importDocument({
      name: form.name,
      docType: form.docType,
      companyId: form.companyId || undefined,
      tags: form.tags || undefined,
      sourceNote: form.sourceNote,
      content: form.content,
    })
    if (doc.status === 'READY') {
      ElMessage.success(`导入成功，已索引 ${doc.chunkCount ?? 0} 个片段`)
    } else {
      ElMessage.error(`索引失败：${doc.errorMessage ?? '未知原因'}`)
    }
    dialogVisible.value = false
    await load()
  } catch {
    /* 拦截器已提示 */
  } finally {
    submitting.value = false
  }
}

async function reindex(row: adminApi.AdminDocument) {
  try {
    const doc = await adminApi.reindexDocument(row.id)
    ElMessage.success(doc.status === 'READY' ? '已重建索引' : `重建失败：${doc.errorMessage ?? ''}`)
    await load()
  } catch {
    /* 拦截器已提示 */
  }
}

async function archive(row: adminApi.AdminDocument) {
  try {
    await ElMessageBox.confirm(
      `下架「${row.name}」？其片段与向量会被清除，用户面试将不再检索到它。`,
      '下架面经',
      { type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await adminApi.archiveDocument(row.id)
    ElMessage.success('已下架')
    await load()
  } catch {
    /* 拦截器已提示 */
  }
}
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">平台面经</h1>
        <p class="page-desc">导入并索引平台面经；面试出题会按公司检索这些内容。</p>
      </div>
      <div class="page-actions">
        <el-select v-model="filters.status" placeholder="全部状态" clearable class="w160" @change="load">
          <el-option v-for="(label, value) in STATUS_LABEL" :key="value" :value="value" :label="label" />
        </el-select>
        <el-select
          v-model="filters.companyId"
          placeholder="全部公司"
          clearable
          filterable
          class="w200"
          @change="load"
        >
          <el-option v-for="c in companies" :key="c.id" :value="c.id" :label="c.name" />
        </el-select>
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" @click="openImport">导入面经</el-button>
      </div>
    </div>

    <ul v-if="isNarrow" class="cards">
      <li v-for="d in documents" :key="d.id" class="card">
        <div class="card-head">
          <div>
            <div class="card-title">{{ d.name }}</div>
            <div class="card-sub">{{ companyName(d.companyId) }} · {{ docTypeLabel(d.docType) }}</div>
          </div>
          <span class="status" :class="STATUS_TONE[d.status] ?? ''">
            {{ STATUS_LABEL[d.status] ?? d.status }}
          </span>
        </div>
        <dl class="card-meta">
          <div>
            <dt>片段</dt>
            <dd class="num">{{ d.chunkCount ?? '—' }}</dd>
          </div>
          <div>
            <dt>来源</dt>
            <dd>{{ d.sourceNote ?? '—' }}</dd>
          </div>
          <div v-if="d.status === 'FAILED' && d.errorMessage">
            <dt>原因</dt>
            <dd>{{ d.errorMessage }}</dd>
          </div>
        </dl>
        <div class="card-foot">
          <el-button link type="primary" :disabled="d.status === 'ARCHIVED'" @click="reindex(d)">重建</el-button>
          <el-button link type="danger" :disabled="d.status === 'ARCHIVED'" @click="archive(d)">下架</el-button>
        </div>
      </li>
    </ul>

    <el-table v-else v-loading="loading" :data="documents" empty-text="还没有平台面经，点右上角导入">
      <el-table-column label="名称" min-width="200" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="cell-strong">{{ row.name }}</span>
        </template>
      </el-table-column>
      <el-table-column label="公司" width="140">
        <template #default="{ row }">
          <span :class="{ muted: !row.companyId }">{{ companyName(row.companyId) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="类型" width="110">
        <template #default="{ row }">{{ docTypeLabel(row.docType) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="110">
        <template #default="{ row }">
          <span class="status" :class="STATUS_TONE[row.status] ?? ''">
            {{ STATUS_LABEL[row.status] ?? row.status }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="片段" width="80" align="right">
        <template #default="{ row }">
          <span class="num">{{ row.chunkCount ?? '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="来源/授权" min-width="160" show-overflow-tooltip>
        <template #default="{ row }">
          <span :class="{ muted: !row.sourceNote }">{{ row.sourceNote ?? '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <div class="row-actions">
            <el-button
              link
              type="primary"
              :disabled="row.status === 'ARCHIVED'"
              @click="reindex(rowAsDoc(row))"
            >
              重建
            </el-button>
            <el-button
              link
              type="danger"
              :disabled="row.status === 'ARCHIVED'"
              @click="archive(rowAsDoc(row))"
            >
              下架
            </el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <p class="note">
      导入为同步索引（切分 → 嵌入 → 写入向量与片段），大文档会多等几秒。换过嵌入模型后需对每篇「重建索引」。
    </p>

    <el-dialog v-model="dialogVisible" title="导入平台面经" width="640px">
      <el-form label-position="top">
        <el-form-item label="文档名" required>
          <el-input v-model="form.name" placeholder="如：字节跳动 · 后端一面面经" />
        </el-form-item>
        <el-form-item label="类型" required>
          <el-select v-model="form.docType" style="width: 100%">
            <el-option v-for="t in DOC_TYPES" :key="t.value" :value="t.value" :label="t.label" />
          </el-select>
        </el-form-item>
        <el-form-item label="关联公司">
          <el-select v-model="form.companyId" clearable filterable placeholder="不选 = 通用考点" style="width: 100%">
            <el-option v-for="c in activeCompanies" :key="c.id" :value="c.id" :label="c.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="标签">
          <el-input v-model="form.tags" placeholder="逗号分隔（可选）" />
        </el-form-item>
        <el-form-item label="来源/授权" required>
          <el-input v-model="form.sourceNote" placeholder="如：牛客网授权转载 / 用户投稿并授权" />
        </el-form-item>
        <el-form-item label="正文" required>
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="10"
            resize="none"
            placeholder="粘贴面经原文（支持 Markdown 章节）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">导入并索引</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.w160 {
  width: 140px;
}

.w200 {
  width: 180px;
}

@media (max-width: 720px) {
  .w160,
  .w200 {
    width: 100%;
  }
}
</style>
