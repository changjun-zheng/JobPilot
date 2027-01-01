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
  <div class="profile page-shell">
    <div class="page-head">
      <div class="page-head-main">
        <div class="page-eyebrow">CAREER PROFILE</div>
        <h1 class="page-title">求职画像</h1>
        <p class="page-desc">告诉 Agent 你是谁、想去哪里。画像会作为每次匹配、面试与简历建议的参考事实。</p>
      </div>
      <div class="page-actions">
        <el-button type="primary" :loading="saving" @click="save">保存画像</el-button>
      </div>
    </div>

    <div class="profile-layout">
      <el-card v-loading="loading" class="panel-card profile-card">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          class="tip"
          title="画像会作为 Agent 的参考事实（通过 profile_get 工具读取），用于岗位匹配、方向建议与简历修改。"
        />

        <el-form label-position="top" class="form">
          <div class="form-grid">
            <el-form-item label="一句话定位" class="span-2">
              <el-input
                v-model="form.headline"
                maxlength="200"
                show-word-limit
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
          </div>
        </el-form>

        <div v-if="updatedAt" class="updated-at">
          <span class="updated-dot" aria-hidden="true"></span>最近更新：{{ updatedAt }}
        </div>
      </el-card>

      <aside class="profile-aside">
        <div class="aside-card">
          <span class="aside-eyebrow">HOW AGENT USES IT</span>
          <h3>Agent 如何使用画像</h3>
          <p>每次需要了解你时，Agent 会通过工具读取这份画像，而不是猜测。</p>
          <div class="aside-steps">
            <div class="aside-step">
              <span class="step-no">01</span>
              <div>
                <strong>profile_get 读取事实</strong>
                <span>定位、技能、目标城市与简历自述</span>
              </div>
            </div>
            <div class="aside-step">
              <span class="step-no">02</span>
              <div>
                <strong>job_match 对比岗位</strong>
                <span>给出匹配优势与需要补齐的差距</span>
              </div>
            </div>
            <div class="aside-step">
              <span class="step-no">03</span>
              <div>
                <strong>interview 生成追问</strong>
                <span>围绕你的项目与目标公司出题</span>
              </div>
            </div>
          </div>
          <div class="aside-tip">
            <span>💡</span>
            <p>信息越具体，岗位匹配与面试建议就越准确。</p>
          </div>
        </div>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.profile-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 280px;
  gap: 18px;
  align-items: start;
}

.profile-card :deep(.el-card__body) {
  padding: 22px 24px 20px;
}

.tip {
  margin-bottom: 20px;
}

.form {
  max-width: none;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 2px 20px;
}

.span-2 {
  grid-column: span 2;
}

.form :deep(.el-form-item) {
  margin-bottom: 18px;
}

.form :deep(.el-form-item__label) {
  margin-bottom: 6px;
}

.updated-at {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-top: 2px;
  color: #94a3b8;
  font-size: 12px;
}

.updated-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #34d399;
}

.profile-aside {
  position: sticky;
  top: 0;
}

.aside-card {
  padding: 20px;
  border: 1px solid rgba(226, 232, 240, 0.88);
  border-radius: 20px;
  background:
    radial-gradient(260px 160px at 100% 0%, rgba(219, 234, 254, 0.75), transparent 70%),
    rgba(255, 255, 255, 0.94);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03), 0 18px 44px -28px rgba(30, 64, 175, 0.25);
}

.aside-eyebrow {
  color: #2563eb;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.13em;
}

.aside-card h3 {
  margin: 8px 0 0;
  color: #0f172a;
  font-size: 16px;
  font-weight: 800;
  letter-spacing: -0.02em;
}

.aside-card > p {
  margin: 8px 0 0;
  color: #64748b;
  font-size: 12.5px;
  line-height: 1.65;
}

.aside-steps {
  display: grid;
  gap: 10px;
  margin-top: 18px;
}

.aside-step {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 11px 12px;
  border: 1px solid #e8eef6;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.85);
}

.step-no {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  flex-shrink: 0;
  border-radius: 9px;
  background: #eff6ff;
  color: #2563eb;
  font-size: 10.5px;
  font-weight: 800;
}

.aside-step strong {
  display: block;
  color: #1e293b;
  font-size: 12.5px;
  font-weight: 700;
}

.aside-step span:last-child {
  display: block;
  margin-top: 2px;
  color: #64748b;
  font-size: 11.5px;
  line-height: 1.5;
}

.aside-tip {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-top: 14px;
  padding: 10px 12px;
  border: 1px solid #fde68a;
  border-radius: 12px;
  background: #fffbeb;
}

.aside-tip span {
  font-size: 13px;
}

.aside-tip p {
  margin: 0;
  color: #92400e;
  font-size: 11.5px;
  line-height: 1.55;
}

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
