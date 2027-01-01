<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { deleteMemory, listMemories, updateMemory, type MemoryItem } from '@/api/memory'

const TYPE_LABEL: Record<string, string> = {
  JOB_PREFERENCE: '求职偏好',
  INTERVIEW_WEAKNESS: '面试弱点',
  PREPARATION_PLAN: '准备计划',
  EXPRESSION_ISSUE: '表达问题',
}
const STATUS_LABEL: Record<string, string> = {
  ACTIVE: '生效中',
  ARCHIVED: '已归档',
}

const loading = ref(false)
const memories = ref<MemoryItem[]>([])
const filters = reactive({ type: '', status: '' })

const dialogVisible = ref(false)
const saving = ref(false)
const editingId = ref('')
const form = reactive({ content: '', type: 'JOB_PREFERENCE', note: '', status: 'ACTIVE' })

function fmtTime(value: string | null): string {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'
}

function fmtConfidence(value: number | null): string {
  return value == null ? '—' : value.toFixed(2)
}

async function load() {
  loading.value = true
  try {
    memories.value = await listMemories({
      type: filters.type || undefined,
      status: filters.status || undefined,
    })
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

onMounted(load)

function openEdit(item: MemoryItem) {
  editingId.value = item.id
  Object.assign(form, {
    content: item.content,
    type: item.type,
    note: item.note ?? '',
    status: item.status,
  })
  dialogVisible.value = true
}

async function save() {
  if (!form.content.trim()) {
    ElMessage.warning('记忆内容不能为空')
    return
  }
  saving.value = true
  try {
    await updateMemory(editingId.value, {
      content: form.content,
      type: form.type,
      note: form.note,
      status: form.status,
    })
    ElMessage.success('已保存')
    dialogVisible.value = false
    await load()
  } catch {
    /* 拦截器已提示（如内容超长） */
  } finally {
    saving.value = false
  }
}

async function remove(item: MemoryItem) {
  try {
    await ElMessageBox.confirm('删除这条长期记忆？删除后 Agent 不会再记起它；审批记录仍保留在草稿上。', '删除记忆', {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteMemory(item.id)
    ElMessage.success('已删除')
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
        <h1 class="page-title">长期记忆</h1>
        <p class="page-desc">Agent 记住的关于你的偏好、弱点与计划。它们由对话生成候选、经你审批后写入；这里可以查看、编辑和删除。</p>
      </div>
      <div class="page-actions">
        <el-select v-model="filters.type" class="filter-select" placeholder="全部类型" clearable @change="load">
          <el-option v-for="(label, value) in TYPE_LABEL" :key="value" :value="value" :label="label" />
        </el-select>
        <el-select v-model="filters.status" class="filter-select" placeholder="全部状态" clearable @change="load">
          <el-option v-for="(label, value) in STATUS_LABEL" :key="value" :value="value" :label="label" />
        </el-select>
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="strip">
      记忆没有直接新建入口：唯一写入路径是「对话 → 生成候选 → 审批中心通过」。这里改的是内容、类型、说明与状态，来源和置信度不可改。
    </div>

    <div v-loading="loading" class="memory-list">
      <ul v-if="memories.length" class="cards">
        <li v-for="m in memories" :key="m.id" class="card">
          <div class="card-head">
            <div class="memory-main">
              <div class="card-title">{{ m.content }}</div>
              <div class="card-sub">{{ TYPE_LABEL[m.type] ?? m.type }}</div>
            </div>
            <span class="status" :class="m.status === 'ACTIVE' ? 'ok' : ''">
              {{ STATUS_LABEL[m.status] ?? m.status }}
            </span>
          </div>

          <dl class="card-meta">
            <div v-if="m.note">
              <dt>说明</dt>
              <dd>{{ m.note }}</dd>
            </div>
            <div>
              <dt>来源</dt>
              <dd>{{ m.source }} · 置信度 {{ fmtConfidence(m.confidence) }}</dd>
            </div>
            <div>
              <dt>更新时间</dt>
              <dd>{{ fmtTime(m.updatedAt) }}</dd>
            </div>
          </dl>

          <div class="card-foot">
            <el-button link type="primary" @click="openEdit(m)">编辑</el-button>
            <el-button link type="danger" @click="remove(m)">删除</el-button>
          </div>
        </li>
      </ul>

      <div v-else-if="!loading" class="empty">
        还没有长期记忆。和助手聊过之后，经你确认的偏好、弱点会出现在这里。
      </div>
    </div>

    <el-dialog v-model="dialogVisible" title="编辑长期记忆" width="560px">
      <el-form label-position="top">
        <el-form-item label="内容" required>
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="4"
            resize="none"
            maxlength="512"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="form.type" style="width: 100%">
            <el-option v-for="(label, value) in TYPE_LABEL" :key="value" :value="value" :label="label" />
          </el-select>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="form.note" maxlength="255" placeholder="补充这条记忆的上下文（可留空）" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio-button v-for="(label, value) in STATUS_LABEL" :key="value" :value="value">
              {{ label }}
            </el-radio-button>
          </el-radio-group>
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
.filter-select {
  width: 150px;
}

.memory-list {
  min-height: 80px;
}

.memory-main {
  min-width: 0;
}

.card-meta {
  margin-top: 12px;
}

@media (max-width: 640px) {
  .filter-select {
    flex: 1;
    width: auto;
    min-width: 130px;
  }
}
</style>
