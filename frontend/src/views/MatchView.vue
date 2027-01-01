<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listCompanies, type PlatformCompany } from '@/api/catalog'
import { getJob, matchJob, type MatchReport } from '@/api/jobs'
import { getProfile, type JobProfile } from '@/api/profile'

const route = useRoute()
const router = useRouter()

const TIER_LABEL: Record<string, string> = {
  BIG_TECH: '大厂',
  MID_TECH: '中厂',
  STARTUP: '初创',
}

const companies = ref<PlatformCompany[]>([])
const profile = ref<JobProfile>()
const form = reactive({ companyId: '', position: '', jobDescription: '' })
const matching = ref(false)
const report = ref<MatchReport | null>(null)
/** 非空表示本次表单是从「找岗位」的某个平台职位带入的（?job=<id>） */
const jobSource = ref('')

/** 画像是否有任何可比对的内容：四个文本字段至少填一个（与后端 hasUsableProfile 同一判据） */
const profileMissing = computed(() => {
  const p = profile.value
  if (!p) return false
  return ![p.headline, p.targetRoles, p.skills, p.summary, p.resumeText].some((v) => v && v.trim())
})

const companyName = computed(() => companies.value.find((c) => c.id === form.companyId)?.name ?? '')

/** 结果里回显的岗位名 = 公司 + 岗位（两者都可选填） */
const jobTitle = computed(() => [companyName.value, form.position.trim()].filter(Boolean).join(' · '))

onMounted(async () => {
  try {
    const [cs, p] = await Promise.all([listCompanies(), getProfile().catch(() => undefined)])
    companies.value = cs
    profile.value = p
  } catch {
    /* 目录拿不到不影响填写 JD */
  }
  const company = typeof route.query.company === 'string' ? route.query.company : ''
  if (company && companies.value.some((c) => c.id === company)) {
    form.companyId = company
  }
  const title = typeof route.query.title === 'string' ? route.query.title : ''
  if (title) form.position = title

  // 从「找岗位」点「匹配诊断」带过来的职位：取详情预填公司、岗位名与 JD
  const jobId = typeof route.query.job === 'string' ? route.query.job : ''
  if (jobId) {
    try {
      const job = await getJob(jobId)
      if (!form.companyId && companies.value.some((c) => c.id === job.companyId)) {
        form.companyId = job.companyId
      }
      if (!form.position) form.position = job.title
      if (!form.jobDescription) form.jobDescription = job.jobDescription
      jobSource.value = `${job.companyName} · ${job.title}`
    } catch {
      /* 职位已下架等由拦截器提示；保留手动填写 */
    }
  }
})

async function runMatch() {
  const jd = form.jobDescription.trim()
  if (!jd) {
    ElMessage.warning('请先粘贴岗位 JD')
    return
  }
  matching.value = true
  try {
    report.value = await matchJob({
      jobTitle: jobTitle.value || undefined,
      jobDescription: jd,
    })
  } catch {
    /* 画像为空 / JD 过长等 400 由拦截器统一提示 */
  } finally {
    matching.value = false
  }
}
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">岗位匹配</h1>
        <p class="page-desc">粘贴一段 JD，对照你的求职画像逐项比对技能与经验，给出命中、缺口和基础匹配分。</p>
      </div>
      <div class="page-actions">
        <el-button @click="router.push('/profile')">查看求职画像</el-button>
      </div>
    </div>

    <div v-if="profileMissing" class="strip">
      你还没有填写求职画像，匹配诊断需要它才能比对。
      <router-link class="inline-link" :to="{ name: 'profile' }">去填写求职画像</router-link>
    </div>

    <div v-if="jobSource" class="strip">
      已从平台职位「{{ jobSource }}」带入公司、岗位名与 JD，可直接开始匹配。
    </div>

    <div class="match-layout">
      <section class="panel panel-pad">
        <h2 class="panel-title">目标岗位</h2>
        <el-form label-position="top" class="match-form" @submit.prevent="runMatch">
          <div class="form-row">
            <el-form-item label="目标公司（可选）">
              <el-select v-model="form.companyId" class="wfull" clearable filterable placeholder="从平台目录选一家公司">
                <el-option
                  v-for="c in companies"
                  :key="c.id"
                  :value="c.id"
                  :label="`${c.name}（${TIER_LABEL[c.tier] ?? c.tier}）`"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="岗位名称（可选）">
              <el-input v-model="form.position" placeholder="如：Java 后端开发" />
            </el-form-item>
          </div>
          <el-form-item label="岗位 JD" required>
            <el-input
              v-model="form.jobDescription"
              type="textarea"
              :rows="12"
              resize="none"
              placeholder="粘贴岗位职责与任职要求原文，越完整比对越准"
            />
          </el-form-item>
        </el-form>
        <div class="match-actions">
          <el-button type="primary" :loading="matching" @click="runMatch">开始匹配</el-button>
          <span class="note">规则比对，不调用模型：按常见技能关键词与年限要求算基础分。</span>
        </div>
      </section>

      <section v-if="report" class="panel panel-pad result">
        <div class="score-row">
          <div class="score">
            <strong class="num">{{ report.score }}</strong>
            <span>/ 100</span>
          </div>
          <div class="score-copy">
            <h2 class="panel-title">{{ report.jobTitle || '岗位匹配结果' }}</h2>
            <p class="note">{{ report.experienceVerdict }}</p>
          </div>
        </div>

        <div class="skill-block">
          <h3>JD 要求技能 <em class="num">{{ report.requiredSkills.length }}</em></h3>
          <div v-if="report.requiredSkills.length" class="tag-row">
            <span v-for="s in report.requiredSkills" :key="s" class="tag">{{ s }}</span>
          </div>
          <p v-else class="note">未识别到常见技能关键词</p>
        </div>

        <div class="skill-block">
          <h3>画像命中 <em class="num ok">{{ report.matchedSkills.length }}</em></h3>
          <div v-if="report.matchedSkills.length" class="tag-row">
            <span v-for="s in report.matchedSkills" :key="s" class="tag hit">{{ s }}</span>
          </div>
          <p v-else class="note">没有命中任何要求技能</p>
        </div>

        <div class="skill-block">
          <h3>缺口 <em class="num gap">{{ report.missingSkills.length }}</em></h3>
          <div v-if="report.missingSkills.length" class="tag-row">
            <span v-for="s in report.missingSkills" :key="s" class="tag miss">{{ s }}</span>
          </div>
          <p v-else class="note">常见技能关键词都已在画像里出现</p>
        </div>

        <p class="note result-note">
          以上是按关键词与年限做的规则比对，只作初步判断；想结合 JD 原文与简历细节要建议，可以到对话里继续问。
        </p>
        <div class="result-actions">
          <el-button type="primary" plain @click="router.push('/chat')">去对话里深聊</el-button>
        </div>
      </section>

      <section v-else class="panel panel-pad placeholder">
        <h2 class="panel-title">匹配结果</h2>
        <p class="note">
          填好左侧的 JD 后点「开始匹配」，这里会列出命中技能、缺口技能、经验判断和基础匹配分。
        </p>
        <ul class="hint-list">
          <li>技能按常见关键词识别（Java、Spring Boot、MySQL、Redis、Kafka、Docker、高并发……）。</li>
          <li>年限看 JD 里的「N 年以上经验 / 工作」写法，与画像里的经验年数比对。</li>
          <li>画像越完整，命中判断越准；去「求职画像」补技能与经历。</li>
        </ul>
      </section>
    </div>
  </div>
</template>

<style scoped>
.wfull {
  width: 100%;
}

.match-layout {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(0, 0.9fr);
  gap: 20px;
  align-items: start;
}

.match-form {
  margin-top: 14px;
}

.form-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 14px;
}

.match-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.score-row {
  display: flex;
  align-items: center;
  gap: 18px;
}

.score {
  display: flex;
  align-items: baseline;
  gap: 4px;
  flex-shrink: 0;
  padding: 14px 18px;
  border-radius: var(--radius-lg);
  background: var(--accent-soft);
  color: var(--accent-strong);
}

.score strong {
  font-size: 34px;
  font-weight: 700;
  line-height: 1;
}

.score span {
  color: var(--text-2);
  font-size: 13px;
}

.score-copy {
  min-width: 0;
}

.score-copy .note {
  margin-top: 4px;
}

.skill-block {
  margin-top: 18px;
}

.skill-block h3 {
  margin: 0 0 8px;
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
}

.skill-block h3 em {
  margin-left: 4px;
  font-style: normal;
  font-weight: 600;
}

.skill-block h3 em.ok {
  color: var(--ok);
}

.skill-block h3 em.gap {
  color: var(--warn);
}

.tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.tag {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: var(--radius-sm);
  background: var(--surface-3);
  color: var(--text-2);
  font-size: 12.5px;
  line-height: 1.6;
}

.tag.hit {
  background: var(--ok-soft);
  color: var(--ok);
}

.tag.miss {
  background: var(--warn-soft);
  color: var(--warn);
}

.result-note {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid var(--border);
}

.result-actions {
  margin-top: 12px;
}

.hint-list {
  margin: 14px 0 0;
  padding-left: 18px;
  color: var(--text-2);
  font-size: 13px;
  line-height: 1.9;
}

@media (max-width: 960px) {
  .match-layout {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .form-row {
    grid-template-columns: 1fr;
  }
}
</style>
