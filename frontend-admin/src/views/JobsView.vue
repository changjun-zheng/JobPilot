<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as adminApi from '@/api/admin'
import { useMediaQuery } from '@/composables/useMediaQuery'

const isNarrow = useMediaQuery('(max-width: 720px)')
const loading = ref(false)
const jobs = ref<adminApi.AdminJob[]>([])
const companies = ref<adminApi.AdminCompany[]>([])
const filterCompanyId = ref('')

const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const form = reactive({ companyId: '', title: '', location: '', jobDescription: '' })
const submitting = ref(false)
const isEditing = computed(() => editingId.value !== null)

async function load() {
  loading.value = true
  try {
    const [js, cs] = await Promise.all([
      adminApi.listJobs(filterCompanyId.value || undefined),
      adminApi.listCompanies(),
    ])
    jobs.value = js
    companies.value = cs
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

onMounted(load)

function openCreate() {
  editingId.value = null
  const firstActive = companies.value.find((c) => c.status === 'ACTIVE')
  Object.assign(form, {
    companyId: filterCompanyId.value || firstActive?.id || '',
    title: '',
    location: '',
    jobDescription: '',
  })
  dialogVisible.value = true
}

function openEdit(row: adminApi.AdminJob) {
  editingId.value = row.id
  Object.assign(form, {
    companyId: row.companyId,
    title: row.title,
    location: row.location ?? '',
    jobDescription: row.jobDescription,
  })
  dialogVisible.value = true
}

async function submit() {
  if (!form.companyId) {
    ElMessage.warning('请选择公司')
    return
  }
  if (!form.title.trim()) {
    ElMessage.warning('请输入职位名称')
    return
  }
  if (!form.jobDescription.trim()) {
    ElMessage.warning('请输入岗位 JD')
    return
  }
  submitting.value = true
  try {
    if (isEditing.value && editingId.value) {
      await adminApi.updateJob(editingId.value, {
        companyId: form.companyId,
        title: form.title,
        location: form.location, // 空串 = 清空地点
        jobDescription: form.jobDescription,
      })
      ElMessage.success('已保存')
    } else {
      await adminApi.createJob({
        companyId: form.companyId,
        title: form.title,
        location: form.location || undefined,
        jobDescription: form.jobDescription,
      })
      ElMessage.success('已创建')
    }
    dialogVisible.value = false
    await load()
  } catch {
    /* 拦截器已提示 */
  } finally {
    submitting.value = false
  }
}

async function toggleStatus(row: adminApi.AdminJob) {
  const archiving = row.status === 'ACTIVE'
  if (archiving) {
    try {
      await ElMessageBox.confirm(
        `下架「${row.title}」？用户端「找岗位」与职位详情将不再显示它（已带入匹配页的内容不受影响）。`,
        '下架职位',
        { type: 'warning' },
      )
    } catch {
      return
    }
  }
  try {
    if (archiving) {
      await adminApi.archiveJob(row.id)
    } else {
      await adminApi.activateJob(row.id)
    }
    ElMessage.success(archiving ? '已下架' : '已上架')
    await load()
  } catch {
    /* 拦截器已提示 */
  }
}

const shortJd = (text: string) => {
  const flat = text.replace(/\s+/g, ' ').trim()
  return flat.length > 60 ? flat.slice(0, 60) + '…' : flat
}

/** el-table 插槽的 row 是宽松类型，窄化到 AdminJob */
const rowAsJob = (row: unknown) => row as adminApi.AdminJob
const companyLabel = (c: adminApi.AdminCompany) =>
  c.status === 'ACTIVE' ? c.name : `${c.name}（已下架）`
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">平台职位</h1>
        <p class="page-desc">
          维护用户端「找岗位」展示的职位与 JD；带有效 JD 的职位可以直接在用户端做匹配诊断。
        </p>
      </div>
      <div class="page-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" @click="openCreate">新建职位</el-button>
      </div>
    </div>

    <div class="panel filter-bar">
      <el-select
        v-model="filterCompanyId"
        class="filter-company"
        placeholder="全部公司"
        clearable
        filterable
        @change="load"
      >
        <el-option v-for="c in companies" :key="c.id" :value="c.id" :label="companyLabel(c)" />
      </el-select>
      <span class="note">共 {{ jobs.length }} 个职位（含已下架）</span>
    </div>

    <ul v-if="isNarrow" class="cards">
      <li v-for="j in jobs" :key="j.id" class="card">
        <div class="card-head">
          <div>
            <div class="card-title">{{ j.title }}</div>
            <div class="card-sub">{{ j.companyName || '未知公司' }}<span v-if="j.location"> · {{ j.location }}</span></div>
          </div>
          <span class="status" :class="j.status === 'ACTIVE' ? 'ok' : ''">
            {{ j.status === 'ACTIVE' ? '在架' : '已下架' }}
          </span>
        </div>
        <p class="card-jd">{{ shortJd(j.jobDescription) }}</p>
        <div class="card-foot">
          <el-button link type="primary" @click="openEdit(j)">编辑</el-button>
          <el-button link :type="j.status === 'ACTIVE' ? 'danger' : 'primary'" @click="toggleStatus(j)">
            {{ j.status === 'ACTIVE' ? '下架' : '上架' }}
          </el-button>
        </div>
      </li>
      <li v-if="!jobs.length && !loading" class="empty">还没有职位，点右上角新建</li>
    </ul>

    <el-table v-else v-loading="loading" :data="jobs" empty-text="还没有职位，点右上角新建">
      <el-table-column label="职位" min-width="200">
        <template #default="{ row }">
          <span class="cell-strong">{{ row.title }}</span>
          <div class="cell-sub">{{ row.companyName || '未知公司' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="地点" width="130">
        <template #default="{ row }">
          <span :class="{ muted: !row.location }">{{ row.location || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="JD 摘要" min-width="240">
        <template #default="{ row }">
          <span class="muted">{{ shortJd(row.jobDescription) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <span class="status" :class="row.status === 'ACTIVE' ? 'ok' : ''">
            {{ row.status === 'ACTIVE' ? '在架' : '已下架' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <div class="row-actions">
            <el-button link type="primary" @click="openEdit(rowAsJob(row))">编辑</el-button>
            <el-button
              link
              :type="row.status === 'ACTIVE' ? 'danger' : 'primary'"
              @click="toggleStatus(rowAsJob(row))"
            >
              {{ row.status === 'ACTIVE' ? '下架' : '上架' }}
            </el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <p class="note">
      用户端只看得到「在架职位 + 在架公司」的职位；公司下架后名下职位一并隐藏。JD 上限 20000 字（与岗位匹配接口同一上限）。
    </p>

    <el-dialog v-model="dialogVisible" :title="isEditing ? '编辑职位' : '新建职位'" width="640px">
      <el-form label-position="top">
        <el-form-item label="公司" required>
          <el-select v-model="form.companyId" filterable placeholder="选择公司" style="width: 100%">
            <el-option v-for="c in companies" :key="c.id" :value="c.id" :label="companyLabel(c)" />
          </el-select>
        </el-form-item>
        <div class="form-row">
          <el-form-item label="职位名称" required>
            <el-input v-model="form.title" placeholder="如：Java 后端开发" />
          </el-form-item>
          <el-form-item label="工作地点">
            <el-input v-model="form.location" placeholder="如：北京 / 杭州（可选）" />
          </el-form-item>
        </div>
        <el-form-item label="岗位 JD" required>
          <el-input
            v-model="form.jobDescription"
            type="textarea"
            :rows="10"
            resize="none"
            placeholder="粘贴岗位职责与任职要求原文（最多 20000 字）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.filter-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 16px;
  margin-bottom: 14px;
}

.filter-company {
  width: 240px;
}

.card-jd {
  margin: 0;
  color: var(--text-2);
  font-size: 13px;
  line-height: 1.7;
}

.cell-sub {
  margin-top: 2px;
  color: var(--text-3);
  font-size: 12.5px;
}

.form-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

@media (max-width: 720px) {
  .filter-company {
    width: 100%;
  }

  .form-row {
    grid-template-columns: 1fr;
  }
}
</style>
