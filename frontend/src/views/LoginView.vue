<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import * as authApi from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const tab = ref<'login' | 'register'>('login')
const submitting = ref(false)

// ── 登录 ──────────────────────────────────────────────
const loginRef = ref<FormInstance>()
const loginForm = reactive({ email: '', password: '' })
const loginRules: FormRules = {
  email: [
    { required: true, message: '请输入邮箱', trigger: 'blur' },
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' },
  ],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

// ── 注册 ──────────────────────────────────────────────
const registerRef = ref<FormInstance>()
const registerForm = reactive({ email: '', password: '', confirm: '', consent: false })

const validateConfirm = (_rule: unknown, value: string, callback: (error?: Error) => void) => {
  if (value !== registerForm.password) {
    callback(new Error('两次输入的密码不一致'))
  } else {
    callback()
  }
}

const registerRules: FormRules = {
  email: [
    { required: true, message: '请输入邮箱', trigger: 'blur' },
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 8, message: '密码至少 8 位', trigger: 'blur' },
  ],
  confirm: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    { validator: validateConfirm, trigger: 'blur' },
  ],
}

// 隐私政策：注册前必须可见
const privacy = ref<authApi.PrivacyNotice | null>(null)
const showPrivacy = ref(false)

watch(tab, async (value) => {
  if (value === 'register' && !privacy.value) {
    try {
      privacy.value = await authApi.getPrivacyNotice()
    } catch {
      /* 拦截器已弹错误提示；隐私政策拿不到时注册会被 consent 校验挡住 */
    }
  }
})

function redirectAfterAuth() {
  const redirect = route.query.redirect
  router.push(typeof redirect === 'string' && redirect ? redirect : { name: 'chat' })
}

async function submitLogin() {
  const form = loginRef.value
  if (!form) return
  const valid = await form.validate().catch(() => false)
  if (!valid) return

  submitting.value = true
  try {
    const { accessToken } = await authApi.login(loginForm.email, loginForm.password)
    auth.setToken(accessToken)
    ElMessage.success('登录成功')
    redirectAfterAuth()
  } catch {
    /* 失败原因（邮箱/密码不正确等）由响应拦截器统一弹出 */
  } finally {
    submitting.value = false
  }
}

async function submitRegister() {
  const form = registerRef.value
  if (!form) return
  const valid = await form.validate().catch(() => false)
  if (!valid) return
  if (!registerForm.consent) {
    ElMessage.warning('请先阅读并同意隐私政策与数据用途说明')
    return
  }

  submitting.value = true
  try {
    const { accessToken } = await authApi.register(registerForm.email, registerForm.password)
    auth.setToken(accessToken)
    ElMessage.success('注册成功，已自动登录')
    redirectAfterAuth()
  } catch {
    /* 已注册 / 密码太短等由响应拦截器统一弹出 */
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-shell">
      <!-- 左：品牌叙事 -->
      <section class="auth-hero" aria-label="JobPilot 产品介绍">
        <div class="hero-mesh" aria-hidden="true"></div>
        <div class="hero-grid" aria-hidden="true"></div>

        <div class="hero-brand">
          <img src="/brand/jobpilot-icon-72.png" alt="" width="36" height="36" class="hero-logo" />
          <span class="hero-brand-name">Job<span>Pilot</span></span>
        </div>

        <div class="hero-copy">
          <span class="hero-eyebrow"><i aria-hidden="true"></i>AI 求职 Copilot</span>
          <h1>把求职流程交给<br /><em>真正懂你的 Agent</em></h1>
          <p>从简历洞察、岗位匹配到面试模拟与投递跟进，一套工具把每一步串起来。</p>
        </div>

        <div class="hero-points">
          <div class="hero-point">
            <span class="point-icon">✦</span>
            <div>
              <strong>多 Agent 协作</strong>
              <span>14 个工具按需调度，回答有依据</span>
            </div>
          </div>
          <div class="hero-point">
            <span class="point-icon">◎</span>
            <div>
              <strong>HITL 人工审批</strong>
              <span>写入长期记忆前必须经过你确认</span>
            </div>
          </div>
          <div class="hero-point">
            <span class="point-icon">◈</span>
            <div>
              <strong>全流程闭环</strong>
              <span>画像 · 匹配 · 面试 · 投递看板</span>
            </div>
          </div>
        </div>

        <div class="hero-foot">
          <span class="hero-foot-dot" aria-hidden="true"></span>
          JobPilot · 你的个人求职工作台
        </div>
      </section>

      <!-- 右：登录 / 注册表单 -->
      <section class="auth-panel">
        <div class="auth-card">
          <div class="mobile-brand">
            <img src="/brand/jobpilot-icon-72.png" alt="" width="36" height="36" />
            <span>Job<em>Pilot</em></span>
          </div>

          <div class="auth-heading">
            <span class="auth-kicker">WELCOME TO JOBPILOT</span>
            <h2>{{ tab === 'login' ? '欢迎回来' : '创建你的账号' }}</h2>
            <p>{{ tab === 'login' ? '登录后继续你的求职进度' : '注册后自动登录，几秒开始使用' }}</p>
          </div>

          <el-tabs v-model="tab" stretch class="auth-tabs">
            <el-tab-pane label="登录" name="login">
              <el-form
                ref="loginRef"
                :model="loginForm"
                :rules="loginRules"
                label-position="top"
                class="auth-form"
                @submit.prevent="submitLogin"
              >
                <el-form-item label="邮箱" prop="email">
                  <el-input
                    v-model="loginForm.email"
                    size="large"
                    placeholder="you@example.com"
                    autocomplete="username"
                  />
                </el-form-item>
                <el-form-item label="密码" prop="password">
                  <el-input
                    v-model="loginForm.password"
                    size="large"
                    type="password"
                    show-password
                    placeholder="请输入密码"
                    autocomplete="current-password"
                    @keyup.enter="submitLogin"
                  />
                </el-form-item>
                <el-button type="primary" size="large" class="submit" :loading="submitting" @click="submitLogin">
                  登录
                </el-button>
              </el-form>
            </el-tab-pane>

            <el-tab-pane label="注册" name="register">
              <el-form
                ref="registerRef"
                :model="registerForm"
                :rules="registerRules"
                label-position="top"
                class="auth-form"
                @submit.prevent="submitRegister"
              >
                <el-form-item label="邮箱" prop="email">
                  <el-input
                    v-model="registerForm.email"
                    size="large"
                    placeholder="you@example.com"
                    autocomplete="username"
                  />
                </el-form-item>
                <el-form-item label="密码" prop="password">
                  <el-input
                    v-model="registerForm.password"
                    size="large"
                    type="password"
                    show-password
                    placeholder="至少 8 位"
                    autocomplete="new-password"
                  />
                </el-form-item>
                <el-form-item label="确认密码" prop="confirm">
                  <el-input
                    v-model="registerForm.confirm"
                    size="large"
                    type="password"
                    show-password
                    placeholder="再次输入密码"
                    autocomplete="new-password"
                  />
                </el-form-item>

                <el-checkbox v-model="registerForm.consent" class="consent">
                  我已阅读并同意
                  <el-link type="primary" :underline="false" @click="showPrivacy = !showPrivacy">
                    隐私政策与数据用途说明
                  </el-link>
                </el-checkbox>
                <el-collapse-transition>
                  <div v-show="showPrivacy" class="privacy-box">
                    <div v-if="privacy" class="privacy-version">版本 {{ privacy.version }}</div>
                    <pre class="privacy-text">{{ privacy?.text ?? '加载中…' }}</pre>
                  </div>
                </el-collapse-transition>

                <el-button type="primary" size="large" class="submit" :loading="submitting" @click="submitRegister">
                  注册并登录
                </el-button>
              </el-form>
            </el-tab-pane>
          </el-tabs>

          <p class="auth-note">继续即代表你认可 JobPilot 对求职数据的审慎处理方式</p>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.auth-page {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 28px;
  background:
    radial-gradient(700px 420px at 12% 8%, rgba(37, 99, 235, 0.12), transparent 65%),
    radial-gradient(760px 460px at 88% 92%, rgba(14, 165, 233, 0.12), transparent 68%);
}

.auth-shell {
  display: grid;
  grid-template-columns: minmax(0, 1.04fr) minmax(0, 0.96fr);
  width: min(1120px, 100%);
  min-height: 690px;
  overflow: hidden;
  border: 1px solid rgba(226, 232, 240, 0.85);
  border-radius: 28px;
  background: #fff;
  box-shadow:
    0 1px 2px rgba(15, 23, 42, 0.04),
    0 46px 110px -52px rgba(15, 23, 42, 0.5);
}

/* ── 左侧品牌区 ─────────────────────────────────────── */
.auth-hero {
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 40px 44px 34px;
  overflow: hidden;
  color: #fff;
  background: linear-gradient(148deg, #0b1224 0%, #14235a 42%, #1d4ed8 100%);
  isolation: isolate;
}

.hero-mesh {
  position: absolute;
  inset: 0;
  z-index: -2;
  background:
    radial-gradient(420px 300px at 88% 12%, rgba(56, 189, 248, 0.34), transparent 68%),
    radial-gradient(360px 300px at 6% 88%, rgba(99, 102, 241, 0.4), transparent 70%);
}

.hero-grid {
  position: absolute;
  inset: 0;
  z-index: -1;
  background-image:
    linear-gradient(rgba(255, 255, 255, 0.055) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.055) 1px, transparent 1px);
  background-size: 36px 36px;
  mask-image: linear-gradient(180deg, rgba(0, 0, 0, 0.85), transparent 82%);
  -webkit-mask-image: linear-gradient(180deg, rgba(0, 0, 0, 0.85), transparent 82%);
}

.hero-brand {
  display: flex;
  align-items: center;
  gap: 10px;
}

.hero-logo {
  display: block;
  width: 36px;
  height: 36px;
}

.hero-brand-name {
  font-size: 20px;
  font-weight: 800;
  letter-spacing: -0.03em;
  color: #fff;
}

.hero-brand-name span {
  color: #93c5fd;
}

.hero-copy {
  margin-top: 76px;
}

.hero-eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 12px;
  border: 1px solid rgba(191, 219, 254, 0.24);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.08);
  color: #dbeafe;
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.04em;
  backdrop-filter: blur(10px);
}

.hero-eyebrow i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #34d399;
  box-shadow: 0 0 0 3px rgba(52, 211, 153, 0.2);
}

.hero-copy h1 {
  margin: 22px 0 0;
  font-size: clamp(32px, 3.3vw, 44px);
  font-weight: 800;
  line-height: 1.22;
  letter-spacing: -0.04em;
  color: #fff;
}

.hero-copy h1 em {
  font-style: normal;
  background: linear-gradient(95deg, #93c5fd 0%, #67e8f9 100%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.hero-copy p {
  max-width: 30em;
  margin: 16px 0 0;
  color: #cbd5e1;
  font-size: 14px;
  line-height: 1.75;
}

.hero-points {
  display: grid;
  gap: 10px;
  margin-top: 44px;
}

.hero-point {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.07);
  backdrop-filter: blur(12px);
  transition: background 0.18s ease, border-color 0.18s ease, transform 0.18s ease;
}

.hero-point:hover {
  background: rgba(255, 255, 255, 0.11);
  border-color: rgba(191, 219, 254, 0.3);
  transform: translateX(3px);
}

.point-icon {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 34px;
  height: 34px;
  border: 1px solid rgba(191, 219, 254, 0.28);
  border-radius: 10px;
  background: rgba(59, 130, 246, 0.24);
  color: #bfdbfe;
  font-size: 15px;
}

.hero-point strong {
  display: block;
  color: #f8fafc;
  font-size: 13px;
  font-weight: 600;
}

.hero-point span {
  display: block;
  margin-top: 2px;
  color: #94a3b8;
  font-size: 11.5px;
}

.hero-foot {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: auto;
  padding-top: 28px;
  color: #94a3b8;
  font-size: 11.5px;
  letter-spacing: 0.02em;
}

.hero-foot-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #60a5fa;
}

/* ── 右侧表单区 ─────────────────────────────────────── */
.auth-panel {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 44px 52px;
  background:
    radial-gradient(360px 240px at 100% 0%, rgba(219, 234, 254, 0.55), transparent 70%),
    #fff;
}

.auth-card {
  width: 100%;
  max-width: 392px;
  animation: jp-rise 0.45s ease both;
}

.mobile-brand {
  display: none;
  align-items: center;
  gap: 10px;
  margin-bottom: 26px;
  color: #0f172a;
  font-size: 20px;
  font-weight: 800;
  letter-spacing: -0.03em;
}

.mobile-brand em {
  font-style: normal;
  color: #2563eb;
}

.mobile-brand img {
  display: block;
  width: 36px;
  height: 36px;
}

.auth-heading {
  margin-bottom: 20px;
}

.auth-kicker {
  display: block;
  margin-bottom: 8px;
  color: #2563eb;
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.14em;
}

.auth-heading h2 {
  margin: 0;
  color: #0f172a;
  font-size: 27px;
  font-weight: 800;
  letter-spacing: -0.03em;
}

.auth-heading p {
  margin: 8px 0 0;
  color: #64748b;
  font-size: 13px;
}

.auth-tabs :deep(.el-tabs__header) {
  margin-bottom: 22px;
}

.auth-tabs :deep(.el-tabs__nav-wrap::after) {
  height: 1px;
  background: #eef2f7;
}

.auth-tabs :deep(.el-tabs__item) {
  height: 42px;
  color: #64748b;
  font-size: 14px;
  font-weight: 600;
}

.auth-tabs :deep(.el-tabs__item.is-active) {
  color: #1d4ed8;
}

.auth-tabs :deep(.el-tabs__active-bar) {
  height: 3px;
  border-radius: 3px;
  background: linear-gradient(90deg, #2563eb, #4f46e5);
}

.auth-form :deep(.el-form-item) {
  margin-bottom: 18px;
}

.auth-form :deep(.el-form-item__label) {
  margin-bottom: 6px;
  color: #475569;
  font-size: 12.5px;
  font-weight: 600;
}

.auth-form :deep(.el-input__wrapper) {
  min-height: 44px;
  border-radius: 11px;
  background: #f8fafc;
  box-shadow: 0 0 0 1px #e2e8f0 inset;
}

.auth-form :deep(.el-input__wrapper:hover) {
  background: #fff;
  box-shadow: 0 0 0 1px #cbd5e1 inset;
}

.auth-form :deep(.el-input__wrapper.is-focus) {
  background: #fff;
  box-shadow: 0 0 0 1px #2563eb inset, 0 0 0 4px rgba(37, 99, 235, 0.1) !important;
}

.submit {
  width: 100%;
  height: 46px;
  margin-top: 6px;
  border-radius: 12px;
  font-size: 15px;
}

.consent {
  margin: 0 0 6px;
  height: auto;
  white-space: normal;
  align-items: flex-start;
}

.consent :deep(.el-checkbox__label) {
  color: #64748b;
  font-size: 12.5px;
  line-height: 1.5;
  white-space: normal;
}

.privacy-box {
  margin: 8px 0 4px;
  padding: 10px 12px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #f8fafc;
}

.privacy-version {
  margin-bottom: 6px;
  color: #64748b;
  font-size: 11.5px;
}

.privacy-text {
  max-height: 150px;
  margin: 0;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: inherit;
  font-size: 12px;
  line-height: 1.6;
  color: #334155;
}

.auth-note {
  margin: 20px 0 0;
  color: #94a3b8;
  font-size: 11.5px;
  text-align: center;
}

@media (max-width: 900px) {
  .auth-page {
    padding: 16px;
  }
  .auth-shell {
    grid-template-columns: 1fr;
    min-height: auto;
    border-radius: 22px;
  }
  .auth-hero {
    display: none;
  }
  .auth-panel {
    padding: 32px 24px;
  }
  .mobile-brand {
    display: flex;
  }
}

@media (prefers-reduced-motion: reduce) {
  .auth-card {
    animation: none;
  }
}
</style>
