<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import * as adminApi from '@/api/admin'
import { useAdminAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAdminAuthStore()

const formRef = ref<FormInstance>()
const form = reactive({ username: '', password: '' })
const submitting = ref(false)

const rules: FormRules = {
  username: [{ required: true, message: '请输入管理员账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

async function submit() {
  const el = formRef.value
  if (!el) return
  const valid = await el.validate().catch(() => false)
  if (!valid) return

  submitting.value = true
  try {
    const { accessToken } = await adminApi.adminLogin(form.username, form.password)
    auth.setToken(accessToken)
    ElMessage.success('登录成功')
    const redirect = route.query.redirect
    router.push(typeof redirect === 'string' && redirect ? redirect : { name: 'companies' })
  } catch {
    /* 失败原因由响应拦截器统一弹出 */
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth">
    <div class="auth-card">
      <div class="auth-brand">
        <img src="/brand/favicon-64x64.png" alt="" width="40" height="40" />
        <span>Job<b>Pilot</b></span>
        <span class="admin-tag">管理后台</span>
      </div>
      <p class="auth-tagline">平台内容维护 · 公司与面经</p>

      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-position="top"
        @submit.prevent="submit"
      >
        <el-form-item label="管理员账号" prop="username">
          <el-input v-model="form.username" size="large" placeholder="管理员账号" autocomplete="username" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            size="large"
            type="password"
            show-password
            placeholder="请输入密码"
            autocomplete="current-password"
            @keyup.enter="submit"
          />
        </el-form-item>
        <el-button type="primary" size="large" class="submit" :loading="submitting" @click="submit">
          登录
        </el-button>
      </el-form>

      <p class="auth-note">
        管理面需后端配置 <code>JOBPILOT_ADMIN_*</code> 环境变量后启用；未配置时登录不可用。
      </p>
    </div>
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

/* 管理端与用户端的区分只靠这一枚中性标签 */
.admin-tag {
  margin-left: 2px;
  padding: 3px 9px;
  border-radius: 999px;
  background: var(--surface-3);
  color: var(--text-2);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0;
}

.auth-tagline {
  margin: 8px 0 22px;
  color: var(--text-2);
  font-size: 13.5px;
}

.submit {
  width: 100%;
  height: 42px;
  margin-top: 4px;
}

.auth-note {
  margin-top: 16px;
  color: var(--text-3);
  font-size: 12px;
  line-height: 1.7;
}

.auth-note code {
  font-family: var(--font-mono);
  font-size: 11.5px;
}
</style>
