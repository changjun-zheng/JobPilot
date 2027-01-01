<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import {
  createApplication,
  deleteApplication,
  getApplicationStats,
  listApplications,
  updateApplication,
  type ApplicationStats,
  type ApplicationStatus,
  type JobApplication,
} from '@/api/application'
import { useMediaQuery } from '@/composables/useMediaQuery'

/** 窄屏把表格换成卡片列表：列太多时横向滚动不如一卡一条清楚 */
const isNarrow = useMediaQuery('(max-width: 720px)')

const STATUSES: ApplicationStatus[] = [
  'WISHLIST',
  'APPLIED',
  'SCREENING',
  'INTERVIEWING',
  'OFFER',
  'REJECTED',
  'WITHDRAWN',
]
const STATUS_LABEL: Record<ApplicationStatus, string> = {
  WISHLIST: '想投',
  APPLIED: '已投递',
  SCREENING: '筛选中',
  INTERVIEWING: '面试中',
  OFFER: 'Offer',
  REJECTED: '被拒',
  WITHDRAWN: '已撤回',
}
/** 状态圆点颜色：推进中的用蓝/暖色，终态用绿/红，其余保持中性 */
const STATUS_TONE: Record<ApplicationStatus, 'accent' | 'warn' | 'ok' | 'danger' | ''> = {
  WISHLIST: '',
  APPLIED: 'accent',
  SCREENING: 'warn',
  INTERVIEWING: 'warn',
  OFFER: 'ok',
  REJECTED: 'danger',
  WITHDRAWN: '',
}

const rows = ref<JobApplication[]>([])
const stats = ref<ApplicationStats>({ total: 0, byStatus: {} })
const loading = ref(false)
const saving = ref(false)
const filterStatus = ref<string>('')
const dialogVisible = ref(false)
const editingId = ref<string | null>(null)

const form = reactive({
  company: '',
  position: '',
  status: 'WISHLIST' as ApplicationStatus,
  appliedAt: '',
  source: '',
  jdDocumentId: '',
  notes: '',
})

const dialogTitle = computed(() => (editingId.value ? '编辑投递' : '新增投递'))
const statCards = computed(() =>
  STATUSES.map((s) => ({ status: s, count: stats.value.byStatus[s] ?? 0 })),
)

async function load() {
  loading.value = true
  try {
    const params: { status?: string } = {}
    if (filterStatus.value) params.status = filterStatus.value
    const [list, summary] = await Promise.all([listApplications(params), getApplicationStats()])
    rows.value = list
    stats.value = summary
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

function pickStatus(status: ApplicationStatus) {
  filterStatus.value = filterStatus.value === status ? '' : status
  void load()
}

function clearFilter() {
  if (!filterStatus.value) return
  filterStatus.value = ''
  void load()
}

function resetForm() {
  form.company = ''
  form.position = ''
  form.status = 'WISHLIST'
  form.appliedAt = ''
  form.source = ''
  form.jdDocumentId = ''
  form.notes = ''
}

function openCreate() {
  editingId.value = null
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: JobApplication) {
  editingId.value = row.id
  form.company = row.company
  form.position = row.position
  form.status = row.status
  form.appliedAt = row.appliedAt ?? ''
  form.source = row.source ?? ''
  form.jdDocumentId = row.jdDocumentId ?? ''
  form.notes = row.notes ?? ''
  dialogVisible.value = true
}

async function save() {
  if (!form.company.trim() || !form.position.trim()) {
    ElMessage.warning('公司和岗位为必填项')
    return
  }
  saving.value = true
  try {
    const payload = {
      company: form.company.trim(),
      position: form.position.trim(),
      status: form.status,
      appliedAt: form.appliedAt || null,
      source: form.source.trim() || null,
      jdDocumentId: form.jdDocumentId.trim() || null,
      notes: form.notes.trim() || null,
    }
    if (editingId.value) {
      await updateApplication(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      await createApplication(payload)
      ElMessage.success('已新增')
    }
    dialogVisible.value = false
    await load()
  } catch {
    /* 拦截器已提示 */
  } finally {
    saving.value = false
  }
}

async function changeStatus(row: JobApplication, status: ApplicationStatus) {
  try {
    await updateApplication(row.id, { status })
    ElMessage.success(`状态已更新为「${STATUS_LABEL[status]}」`)
    await load()
  } catch {
    /* 拦截器已提示 */
  }
}

async function remove(row: JobApplication) {
  try {
    await ElMessageBox.confirm(`确认删除「${row.company} · ${row.position}」的投递记录？`, '删除投递', {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteApplication(row.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    /* 拦截器已提示 */
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">投递看板</h1>
        <p class="page-desc">集中记录每一次投递，从「想投」到「Offer」一眼看清进度。</p>
      </div>
      <div class="page-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" @click="openCreate">
          <el-icon><Plus /></el-icon>
          新增投递
        </el-button>
      </div>
    </div>

    <div class="summary" role="group" aria-label="按状态筛选">
      <button
        type="button"
        class="summary-item"
        :class="{ active: !filterStatus }"
        :aria-pressed="!filterStatus"
        @click="clearFilter"
      >
        <span class="summary-label">全部</span>
        <span class="summary-count num">{{ stats.total }}</span>
      </button>
      <button
        v-for="c in statCards"
        :key="c.status"
        type="button"
        class="summary-item"
        :class="{ active: filterStatus === c.status }"
        :aria-pressed="filterStatus === c.status"
        @click="pickStatus(c.status)"
      >
        <span class="summary-label">{{ STATUS_LABEL[c.status] }}</span>
        <span class="summary-count num">{{ c.count }}</span>
      </button>
    </div>

    <ul v-if="isNarrow" v-loading="loading" class="cards">
      <li v-for="row in rows" :key="row.id" class="card">
        <div class="card-head">
          <span class="card-title">{{ row.company }}</span>
          <span class="status" :class="STATUS_TONE[row.status as ApplicationStatus] ?? ''">
            {{ STATUS_LABEL[row.status as ApplicationStatus] ?? row.status }}
          </span>
        </div>
        <p class="card-sub">{{ row.position }}</p>
        <dl v-if="row.appliedAt || row.source || row.notes" class="card-meta">
          <div v-if="row.appliedAt">
            <dt>投递日期</dt>
            <dd>{{ row.appliedAt }}</dd>
          </div>
          <div v-if="row.source">
            <dt>来源</dt>
            <dd>{{ row.source }}</dd>
          </div>
          <div v-if="row.notes">
            <dt>备注</dt>
            <dd>{{ row.notes }}</dd>
          </div>
        </dl>
        <div class="card-foot">
          <el-dropdown
            trigger="click"
            @command="(s: ApplicationStatus) => changeStatus(row as JobApplication, s)"
          >
            <el-button link type="primary">改状态</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-for="s in STATUSES" :key="s" :command="s">
                  {{ STATUS_LABEL[s] }}
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button link type="primary" @click="openEdit(row as JobApplication)">编辑</el-button>
          <el-button link type="danger" @click="remove(row as JobApplication)">删除</el-button>
        </div>
      </li>
    </ul>
    <p v-if="isNarrow && !loading && rows.length === 0" class="empty">还没有投递记录，先新增一条吧</p>

    <el-table v-if="!isNarrow" v-loading="loading" :data="rows" empty-text="还没有投递记录，先新增一条吧">
      <el-table-column label="公司" min-width="150">
        <template #default="{ row }">
          <span class="cell-strong">{{ row.company }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="position" label="岗位" min-width="170" />
      <el-table-column label="状态" width="130">
        <template #default="{ row }">
          <span class="status" :class="STATUS_TONE[row.status as ApplicationStatus] ?? ''">
            {{ STATUS_LABEL[row.status as ApplicationStatus] ?? row.status }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="投递日期" width="120">
        <template #default="{ row }">
          <span class="num">{{ row.appliedAt ?? '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="来源" width="120">
        <template #default="{ row }">
          <span :class="{ muted: !row.source }">{{ row.source || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="备注" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <span :class="{ muted: !row.notes }">{{ row.notes || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="190" fixed="right">
        <template #default="{ row }">
          <div class="row-actions">
            <el-dropdown
              trigger="click"
              @command="(s: ApplicationStatus) => changeStatus(row as JobApplication, s)"
            >
              <el-button link type="primary">改状态</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-for="s in STATUSES" :key="s" :command="s">
                    {{ STATUS_LABEL[s] }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button link type="primary" @click="openEdit(row as JobApplication)">编辑</el-button>
            <el-button link type="danger" @click="remove(row as JobApplication)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="560px">
      <el-form label-position="top" class="form-grid">
        <el-form-item label="公司" required>
          <el-input v-model="form.company" maxlength="120" placeholder="如：字节跳动" />
        </el-form-item>
        <el-form-item label="岗位" required>
          <el-input v-model="form.position" maxlength="160" placeholder="如：Java 后端开发" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status" style="width: 100%">
            <el-option v-for="s in STATUSES" :key="s" :label="STATUS_LABEL[s]" :value="s" />
          </el-select>
        </el-form-item>
        <el-form-item label="投递日期">
          <el-date-picker v-model="form.appliedAt" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="来源">
          <el-input v-model="form.source" maxlength="80" placeholder="官网 / 内推 / 招聘平台" />
        </el-form-item>
        <el-form-item label="JD 文档 ID">
          <el-input v-model="form.jdDocumentId" placeholder="知识库文档 ID（可选）" />
        </el-form-item>
        <el-form-item label="备注" class="span-2">
          <el-input v-model="form.notes" type="textarea" :rows="3" resize="none" maxlength="1000" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
/* 状态汇总：每格一张小卡，点哪张就按哪个状态筛；选中格用品牌蓝描边 + 浅蓝底 */
.summary {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: 12px;
}

.summary-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 14px 16px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface);
  box-shadow: var(--shadow-card);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.12s ease, background-color 0.12s ease, box-shadow 0.12s ease;
}

.summary-item:hover {
  border-color: var(--border-strong);
}

.summary-item.active {
  border-color: var(--accent);
  background: var(--accent-soft);
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.1);
}

.summary-label {
  color: var(--text-2);
  font-size: 12.5px;
}

.summary-item.active .summary-label {
  color: var(--accent-strong);
  font-weight: 600;
}

.summary-count {
  color: var(--text);
  font-size: 22px;
  font-weight: 700;
  line-height: 1.15;
  letter-spacing: -0.01em;
}

.summary-item.active .summary-count {
  color: var(--accent-strong);
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
}

.span-2 {
  grid-column: span 2;
}

@media (max-width: 1080px) {
  .summary {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}

@media (max-width: 560px) {
  .summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .form-grid {
    grid-template-columns: 1fr;
  }

  .span-2 {
    grid-column: span 1;
  }
}
</style>
