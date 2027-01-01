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
    auth.setSession(accessToken, loginForm.email)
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
    auth.setSession(accessToken, registerForm.email)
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
  <div class="auth">
    <div class="auth-card">
      <div class="auth-brand">
        <img src="/brand/jobpilot-icon-72.png" alt="" width="40" height="40" />
        <span>Job<b>Pilot</b></span>
      </div>
      <p class="auth-tagline">
        {{ tab === 'login' ? '登录后继续你的求职进度' : '注册后自动登录，几秒开始使用' }}
      </p>

      <div class="seg" role="tablist" aria-label="登录或注册">
        <button
          type="button"
          role="tab"
          :aria-selected="tab === 'login'"
          :class="{ active: tab === 'login' }"
          @click="tab = 'login'"
        >
          登录
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="tab === 'register'"
          :class="{ active: tab === 'register' }"
          @click="tab = 'register'"
        >
          注册
        </button>
      </div>

      <div v-if="tab === 'login'" role="tabpanel">
        <el-form
          ref="loginRef"
          :model="loginForm"
          :rules="loginRules"
          label-position="top"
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
      </div>

      <div v-else role="tabpanel">
        <el-form
          ref="registerRef"
          :model="registerForm"
          :rules="registerRules"
          label-position="top"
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
      </div>

      <p class="auth-note">继续即代表你认可 JobPilot 对求职数据的审慎处理方式</p>
    </div>
    <p class="auth-foot">JobPilot · 简历、岗位、面试与投递，都在一个地方</p>
  </div>
</template>

<style scoped>
.auth {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  padding: 32px 16px;
  background: var(--bg);
}

.auth-card {
  width: 100%;
  max-width: 400px;
  padding: 32px 32px 28px;
  border: 1px solid var(--border);
  border-radius: 18px;
  background: var(--surface);
  box-shadow: 0 12px 32px -12px rgba(15, 23, 42, 0.12), var(--shadow-card);
}

.auth-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.02em;
}

.auth-brand img {
  display: block;
  width: 40px;
  height: 40px;
}

.auth-brand b {
  color: var(--accent);
  font-weight: 700;
}

.auth-tagline {
  margin-top: 8px;
  color: var(--text-2);
  font-size: 13.5px;
}

/* 登录 / 注册切换：与顶栏胶囊导航同一套形态 */
.seg {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 2px;
  margin: 22px 0 20px;
  padding: 4px;
  border-radius: 999px;
  background: var(--surface-3);
}

.seg button {
  height: 34px;
  border: none;
  border-radius: 999px;
  background: transparent;
  color: var(--text-2);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.12s ease, color 0.12s ease, box-shadow 0.12s ease;
}

.seg button:hover {
  color: var(--text);
}

.seg button.active {
  background: var(--surface);
  color: var(--accent-strong);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.08), 0 0 0 1px rgba(15, 23, 42, 0.04);
}

.submit {
  width: 100%;
  height: 42px;
  margin-top: 4px;
}

.consent {
  height: auto;
  margin: 0 0 14px;
  white-space: normal;
}

.consent :deep(.el-checkbox__label) {
  line-height: 1.5;
}

.privacy-box {
  margin: -4px 0 14px;
  padding: 10px 12px;
  border: 1px solid var(--border);
  border-radius: var(--radius);
  background: var(--surface-2);
}

.privacy-version {
  color: var(--text-3);
  font-size: 12px;
}

.privacy-text {
  max-height: 180px;
  margin: 6px 0 0;
  overflow: auto;
  color: var(--text-2);
  font-family: var(--font);
  font-size: 12.5px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.auth-note {
  margin-top: 16px;
  color: var(--text-3);
  font-size: 12px;
  text-align: center;
}

.auth-foot {
  margin-top: 20px;
  color: var(--text-3);
  font-size: 12px;
  text-align: center;
}
</style>
