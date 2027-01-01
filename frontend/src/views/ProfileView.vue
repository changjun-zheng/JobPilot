<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getProfile, saveProfile } from '@/api/profile'

const loading = ref(false)
const saving = ref(false)
const updatedAt = ref<string | null>(null)

const form = reactive({
  headline: '',
  targetRoles: '',
  targetCities: '',
  skills: '',
  yearsExperience: undefined as number | undefined,
  education: '',
  summary: '',
  resumeText: '',
})

async function load() {
  loading.value = true
  try {
    const data = await getProfile()
    form.headline = data.headline ?? ''
    form.targetRoles = data.targetRoles ?? ''
    form.targetCities = data.targetCities ?? ''
    form.skills = data.skills ?? ''
    form.yearsExperience = data.yearsExperience ?? undefined
    form.education = data.education ?? ''
    form.summary = data.summary ?? ''
    form.resumeText = data.resumeText ?? ''
    updatedAt.value = data.updatedAt
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

async function save() {
  saving.value = true
  try {
    const saved = await saveProfile({
      headline: form.headline.trim() || null,
      targetRoles: form.targetRoles.trim() || null,
      targetCities: form.targetCities.trim() || null,
      skills: form.skills.trim() || null,
      yearsExperience: form.yearsExperience ?? null,
      education: form.education.trim() || null,
      summary: form.summary.trim() || null,
      resumeText: form.resumeText.trim() || null,
    })
    updatedAt.value = saved.updatedAt
    ElMessage.success('求职画像已保存')
  } catch {
    /* 拦截器已提示 */
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="profile">
    <el-card v-loading="loading">
      <template #header>
        <div class="head">
          <span>求职画像</span>
          <el-button type="primary" :loading="saving" @click="save">保存画像</el-button>
        </div>
      </template>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="tip"
        title="画像会作为 Agent 的参考事实（通过 profile_get 工具读取），用于岗位匹配、方向建议与简历修改。"
      />

      <el-form label-width="110px" class="form">
        <el-form-item label="一句话定位">
          <el-input v-model="form.headline" maxlength="200" show-word-limit placeholder="如：2028 届软件工程，主攻 Java 后端 + AI Agent" />
        </el-form-item>
        <el-form-item label="目标岗位">
          <el-input v-model="form.targetRoles" type="textarea" :rows="2" maxlength="1000" placeholder="如：Java 后端开发、AI 应用开发" />
        </el-form-item>
        <el-form-item label="目标城市">
          <el-input v-model="form.targetCities" maxlength="500" placeholder="如：杭州、深圳、北京" />
        </el-form-item>
        <el-form-item label="技能">
          <el-input v-model="form.skills" type="textarea" :rows="3" placeholder="如：Java 21 / Spring Boot / MySQL / Redis / Vue 3 / RAG / Agent" />
        </el-form-item>
        <el-form-item label="相关经验年数">
          <el-input-number v-model="form.yearsExperience" :min="0" :max="60" :precision="0" placeholder="实习/项目经验可填 0" />
        </el-form-item>
        <el-form-item label="教育背景">
          <el-input v-model="form.education" maxlength="200" placeholder="如：软件工程本科 · 2028 届" />
        </el-form-item>
        <el-form-item label="个人总结">
          <el-input v-model="form.summary" type="textarea" :rows="3" maxlength="2000" show-word-limit placeholder="优势、项目亮点、求职意向" />
        </el-form-item>
        <el-form-item label="简历自述">
          <el-input v-model="form.resumeText" type="textarea" :rows="6" maxlength="20000" show-word-limit placeholder="粘贴简历纯文本；长材料也可上传到知识库" />
        </el-form-item>
      </el-form>

      <div v-if="updatedAt" class="muted">最近更新：{{ updatedAt }}</div>
    </el-card>
  </div>
</template>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.tip {
  margin-bottom: 16px;
}
.form {
  max-width: 820px;
}
.muted {
  color: #64748b;
  font-size: 12.5px;
  margin-top: 8px;
}
</style>
