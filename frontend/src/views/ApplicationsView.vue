<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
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
const STATUS_TAG: Record<ApplicationStatus, 'info' | 'primary' | 'warning' | 'success' | 'danger'> = {
  WISHLIST: 'info',
  APPLIED: 'primary',
  SCREENING: 'warning',
  INTERVIEWING: 'warning',
  OFFER: 'success',
  REJECTED: 'danger',
  WITHDRAWN: 'info',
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
  <div class="applications page-shell">
    <div class="page-head">
      <div class="page-head-main">
        <div class="page-eyebrow">APPLICATION TRACKER</div>
        <h1 class="page-title">投递看板</h1>
        <p class="page-desc">集中记录每一次投递，从「想投」到「Offer」一眼看清进度。</p>
      </div>
      <div class="page-actions">
        <el-select v-model="filterStatus" clearable placeholder="按状态筛选" style="width: 150px" @change="load">
          <el-option v-for="s in STATUSES" :key="s" :label="STATUS_LABEL[s]" :value="s" />
        </el-select>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增投递</el-button>
      </div>
    </div>

    <el-card class="panel-card">
      <div class="stats">
        <button
          v-for="c in statCards"
          :key="c.status"
          type="button"
          class="stat"
          :class="[`status-${c.status.toLowerCase()}`, { active: filterStatus === c.status }]"
          @click="pickStatus(c.status)"
        >
          <span class="stat-top"><i class="stat-dot" aria-hidden="true"></i>{{ STATUS_LABEL[c.status] }}</span>
          <span class="stat-count">{{ c.count }}</span>
        </button>
      </div>

      <el-table v-loading="loading" :data="rows" border empty-text="还没有投递记录，先新增一条吧">
        <el-table-column prop="company" label="公司" min-width="150" />
        <el-table-column prop="position" label="岗位" min-width="170" />
        <el-table-column label="状态" width="130">
          <template #default="{ row }">
            <el-tag :type="STATUS_TAG[row.status as ApplicationStatus] ?? 'info'">
              {{ STATUS_LABEL[row.status as ApplicationStatus] ?? row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="投递日期" width="120">
          <template #default="{ row }">{{ row.appliedAt ?? '—' }}</template>
        </el-table-column>
        <el-table-column label="来源" width="120">
          <template #default="{ row }">{{ row.source || '—' }}</template>
        </el-table-column>
        <el-table-column label="备注" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.notes || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <el-dropdown trigger="click" @command="(s: ApplicationStatus) => changeStatus(row as JobApplication, s)">
              <el-button size="small">改状态</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-for="s in STATUSES" :key="s" :command="s">
                    {{ STATUS_LABEL[s] }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button size="small" class="gap" @click="openEdit(row as JobApplication)">编辑</el-button>
            <el-button size="small" type="danger" text @click="remove(row as JobApplication)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="560px">
      <el-form label-width="84px">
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
        <el-form-item label="备注">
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
.stats {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 18px;
}

.stat {
  --tone: #64748b;
  --tone-soft: #f1f5f9;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  padding: 12px 14px;
  border: 1px solid #e8eef6;
  border-radius: 14px;
  background: #fbfdff;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: transform 0.16s ease, border-color 0.16s ease, box-shadow 0.16s ease, background 0.16s ease;
}

.stat:hover {
  border-color: var(--tone);
  background: #fff;
  transform: translateY(-1px);
}

.stat.active {
  border-color: var(--tone);
  background: #fff;
  box-shadow: 0 10px 20px -16px var(--tone), 0 0 0 3px color-mix(in srgb, var(--tone) 10%, transparent);
}

.stat-top {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #64748b;
  font-size: 12px;
  font-weight: 600;
}

.stat-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--tone);
  box-shadow: 0 0 0 3px var(--tone-soft);
}

.stat-count {
  color: #0f172a;
  font-size: 24px;
  font-weight: 800;
  line-height: 1.1;
  letter-spacing: -0.02em;
}

.status-wishlist { --tone: #64748b; --tone-soft: #e2e8f0; }
.status-applied { --tone: #2563eb; --tone-soft: #dbeafe; }
.status-screening { --tone: #d97706; --tone-soft: #fef3c7; }
.status-interviewing { --tone: #7c3aed; --tone-soft: #ede9fe; }
.status-offer { --tone: #059669; --tone-soft: #d1fae5; }
.status-rejected { --tone: #e11d48; --tone-soft: #ffe4e6; }
.status-withdrawn { --tone: #94a3b8; --tone-soft: #e2e8f0; }

.gap {
  margin-left: 6px;
}

@media (max-width: 1080px) {
  .stats {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
