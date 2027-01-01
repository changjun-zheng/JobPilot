<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Aim, EditPen, Microphone } from '@element-plus/icons-vue'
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
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">求职画像</h1>
        <p class="page-desc">告诉 Agent 你是谁、想去哪里。它会作为岗位匹配、面试提问与简历建议的参考事实。</p>
      </div>
      <div class="page-actions">
        <el-button type="primary" :loading="saving" @click="save">保存画像</el-button>
      </div>
    </div>

    <div v-loading="loading" class="profile-layout">
      <div class="panel panel-pad">
        <el-form label-position="top" class="form-grid">
          <el-form-item label="一句话定位" class="span-2">
            <el-input
              v-model="form.headline"
              maxlength="200"
              placeholder="如：2028 届软件工程，主攻 Java 后端 + AI Agent"
            />
          </el-form-item>
          <el-form-item label="目标岗位">
            <el-input
              v-model="form.targetRoles"
              type="textarea"
              :rows="2"
              resize="none"
              maxlength="1000"
              placeholder="如：Java 后端开发、AI 应用开发"
            />
          </el-form-item>
          <el-form-item label="目标城市">
            <el-input
              v-model="form.targetCities"
              maxlength="500"
              placeholder="如：杭州、深圳、北京"
            />
          </el-form-item>
          <el-form-item label="技能" class="span-2">
            <el-input
              v-model="form.skills"
              type="textarea"
              :rows="3"
              resize="none"
              placeholder="如：Java 21 / Spring Boot / MySQL / Redis / Vue 3 / RAG / Agent"
            />
          </el-form-item>
          <el-form-item label="相关经验年数">
            <el-input-number
              v-model="form.yearsExperience"
              :min="0"
              :max="60"
              :precision="0"
              placeholder="实习/项目经验可填 0"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="教育背景">
            <el-input
              v-model="form.education"
              maxlength="200"
              placeholder="如：软件工程本科 · 2028 届"
            />
          </el-form-item>
          <el-form-item label="个人总结" class="span-2">
            <el-input
              v-model="form.summary"
              type="textarea"
              :rows="3"
              resize="none"
              maxlength="2000"
              show-word-limit
              placeholder="优势、项目亮点、求职意向"
            />
          </el-form-item>
          <el-form-item label="简历自述" class="span-2">
            <el-input
              v-model="form.resumeText"
              type="textarea"
              :rows="6"
              resize="none"
              maxlength="20000"
              show-word-limit
              placeholder="粘贴简历纯文本；长材料也可上传到知识库"
            />
          </el-form-item>
        </el-form>
      </div>

      <aside class="panel panel-pad profile-aside">
        <h2 class="panel-title">这份画像会用在哪里</h2>
        <p class="note aside-note">Agent 需要了解你时会读取这份画像，而不是凭对话猜测。</p>
        <ul class="feature-list">
          <li>
            <span class="feature-icon" aria-hidden="true"><el-icon><Aim /></el-icon></span>
            <div>
              <strong>岗位匹配</strong>
              <span>对照目标岗位，给出优势与需要补齐的差距</span>
            </div>
          </li>
          <li>
            <span class="feature-icon" aria-hidden="true"><el-icon><Microphone /></el-icon></span>
            <div>
              <strong>面试提问</strong>
              <span>围绕你的项目和目标公司追问</span>
            </div>
          </li>
          <li>
            <span class="feature-icon" aria-hidden="true"><el-icon><EditPen /></el-icon></span>
            <div>
              <strong>简历建议</strong>
              <span>结合定位与技能给出修改方向</span>
            </div>
          </li>
        </ul>
        <p class="note aside-note">信息越具体，建议越准确。</p>
      </aside>
    </div>

    <p v-if="updatedAt" class="note">最近更新：{{ updatedAt }}</p>
  </div>
</template>

<style scoped>
.profile-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 20px;
  align-items: start;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
  max-width: 760px;
}

.span-2 {
  grid-column: span 2;
}

/* 顶栏是吸顶的，侧栏吸顶位置要让出顶栏高度 */
.profile-aside {
  position: sticky;
  top: 84px;
}

.aside-note {
  margin-top: 8px;
}

.feature-list + .aside-note {
  margin-top: 18px;
}

/* 功能条目样式见全局 style.css 的 .feature-list */

@media (max-width: 1080px) {
  .profile-layout {
    grid-template-columns: 1fr;
  }

  .profile-aside {
    position: static;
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
