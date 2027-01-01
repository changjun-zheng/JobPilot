<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import * as authApi from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

/** 父级（移动端抽屉）用来在跳转后关闭自己 */
const emit = defineEmits<{ navigate: [] }>()

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const groups = [
  {
    label: '工作区',
    items: [
      { to: '/chat', label: '对话' },
      { to: '/approvals', label: '审批中心' },
      { to: '/applications', label: '投递看板' },
    ],
  },
  {
    label: '求职资料',
    items: [
      { to: '/profile', label: '求职画像' },
      { to: '/interview', label: '面试模拟' },
      { to: '/knowledge', label: '知识库' },
    ],
  },
]

const isActive = (path: string) => route.path === path

async function logout() {
  try {
    await ElMessageBox.confirm('确定退出登录？', '退出登录', { type: 'warning' })
  } catch {
    return // 用户取消
  }
  // 无论服务端注销是否成功，都清掉本地令牌，避免卡在半登录态
  try {
    await authApi.logout()
  } catch {
    /* 忽略：本地登出不受影响 */
  } finally {
    auth.clear()
    emit('navigate')
    router.push({ name: 'login' })
  }
}
</script>

<template>
  <div class="side-nav">
    <router-link to="/chat" class="brand" @click="emit('navigate')">
      <img class="brand-mark" src="/brand/jobpilot-icon-68.png" alt="" width="28" height="28" />
      <span>Job<b>Pilot</b></span>
    </router-link>

    <nav class="nav" aria-label="主导航">
      <div v-for="group in groups" :key="group.label" class="nav-group">
        <div class="nav-label">{{ group.label }}</div>
        <router-link
          v-for="item in group.items"
          :key="item.to"
          :to="item.to"
          class="nav-item"
          :class="{ active: isActive(item.to) }"
          @click="emit('navigate')"
        >
          {{ item.label }}
        </router-link>
      </div>
    </nav>

    <div class="nav-foot">
      <router-link
        to="/account"
        class="nav-item"
        :class="{ active: isActive('/account') }"
        @click="emit('navigate')"
      >
        账号
      </router-link>
      <button type="button" class="nav-item nav-btn" @click="logout">退出登录</button>
    </div>
  </div>
</template>

<style scoped>
.side-nav {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 4px 8px 16px;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
  letter-spacing: -0.01em;
  text-decoration: none;
}

.brand-mark {
  display: block;
  width: 28px;
  height: 28px;
}

.brand b {
  color: var(--accent);
  font-weight: 600;
}

.nav {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.nav-label {
  padding: 0 10px 4px;
  color: var(--text-3);
  font-size: 11.5px;
  letter-spacing: 0.02em;
}

.nav-item {
  display: flex;
  align-items: center;
  width: 100%;
  height: 34px;
  padding: 0 10px;
  border: 1px solid transparent;
  border-radius: var(--radius);
  background: none;
  color: var(--text-2);
  font-size: 13.5px;
  text-align: left;
  text-decoration: none;
  cursor: pointer;
  transition: background-color 0.12s ease, color 0.12s ease;
}

.nav-item:hover {
  background: rgba(23, 23, 26, 0.05);
  color: var(--text);
}

.nav-item.active {
  border-color: var(--border);
  background: var(--surface);
  color: var(--text);
  font-weight: 600;
}

.nav-btn {
  color: var(--text-3);
}

.nav-btn:hover {
  color: var(--danger);
}

.nav-foot {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-top: auto;
  padding-top: 12px;
  border-top: 1px solid var(--border);
}
</style>
