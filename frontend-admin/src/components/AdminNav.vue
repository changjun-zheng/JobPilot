<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useAdminAuthStore } from '@/stores/auth'

/** 父级（移动端抽屉）用来在跳转后关闭自己 */
const emit = defineEmits<{ navigate: [] }>()

const route = useRoute()
const router = useRouter()
const auth = useAdminAuthStore()

const items = [
  { to: '/companies', label: '公司与岗位' },
  { to: '/documents', label: '平台面经' },
]

const isActive = (path: string) => route.path === path

async function logout() {
  try {
    await ElMessageBox.confirm('确定退出管理后台？', '退出登录', { type: 'warning' })
  } catch {
    return // 用户取消
  }
  // 管理令牌无服务端撤销（无黑名单，见设计草案：多管理员与操作留痕后置）——清本地即可
  auth.clear()
  emit('navigate')
  router.push({ name: 'login' })
}
</script>

<template>
  <div class="side-nav">
    <div class="brand">
      <img class="brand-mark" src="/brand/favicon-64x64.png" alt="" width="28" height="28" />
      <span>Job<b>Pilot</b></span>
      <span class="admin-tag">管理后台</span>
    </div>

    <nav class="nav" aria-label="主导航">
      <router-link
        v-for="item in items"
        :key="item.to"
        :to="item.to"
        class="nav-item"
        :class="{ active: isActive(item.to) }"
        @click="emit('navigate')"
      >
        {{ item.label }}
      </router-link>
    </nav>

    <div class="nav-foot">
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
  gap: 9px;
  padding: 4px 8px 16px;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
  letter-spacing: -0.01em;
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

/* 管理端与用户端唯一的颜色差异：这一枚暖色标签 */
.admin-tag {
  padding: 2px 6px;
  border: 1px solid #ecd9b8;
  border-radius: 5px;
  background: #fdf7ec;
  color: #a15c07;
  font-size: 11px;
  font-weight: 500;
  letter-spacing: 0;
}

.nav {
  display: flex;
  flex-direction: column;
  gap: 2px;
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
