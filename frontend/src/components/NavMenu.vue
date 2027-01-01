<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { SwitchButton } from '@element-plus/icons-vue'
import { useLogout } from '@/composables/useLogout'
import { NAV_GROUPS } from '@/nav'
import { useAuthStore } from '@/stores/auth'

/** 父级（移动端抽屉）用来在跳转后关闭自己 */
const emit = defineEmits<{ navigate: [] }>()

const route = useRoute()
const auth = useAuthStore()
const logout = useLogout()

const initial = computed(() => auth.email?.trim().charAt(0).toUpperCase() || '我')

async function onLogout() {
  await logout()
  emit('navigate')
}
</script>

<template>
  <div class="nav-menu">
    <router-link to="/chat" class="brand" @click="emit('navigate')">
      <img class="brand-mark" src="/brand/jobpilot-icon-68.png" alt="" width="32" height="32" />
      <span>Job<b>Pilot</b></span>
    </router-link>

    <nav class="nav" aria-label="主导航">
      <div v-for="group in NAV_GROUPS" :key="group.title" class="nav-group">
        <div class="nav-label">{{ group.title }}</div>
        <router-link
          v-for="item in group.items"
          :key="item.to"
          :to="item.to"
          class="nav-item"
          :class="{ active: route.path === item.to }"
          @click="emit('navigate')"
        >
          <el-icon><component :is="item.icon" /></el-icon>
          <span>{{ item.label }}</span>
        </router-link>
      </div>
    </nav>

    <div class="nav-foot">
      <div class="nav-user">
        <span class="avatar">{{ initial }}</span>
        <span class="nav-mail">{{ auth.email ?? '已登录' }}</span>
      </div>
      <button type="button" class="nav-item nav-btn" @click="onLogout">
        <el-icon><SwitchButton /></el-icon>
        <span>退出登录</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.nav-menu {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 4px 8px 18px;
  color: var(--text);
  font-size: 18px;
  font-weight: 700;
  letter-spacing: -0.02em;
  text-decoration: none;
}

.brand-mark {
  display: block;
  width: 32px;
  height: 32px;
}

.brand b {
  color: var(--accent);
  font-weight: 700;
}

.nav {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.nav-label {
  padding: 0 10px 6px;
  color: var(--text-3);
  font-size: 12px;
  font-weight: 500;
}

.nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  height: 40px;
  padding: 0 10px;
  border: none;
  border-radius: 10px;
  background: none;
  color: var(--text-2);
  font-size: 14px;
  font-weight: 500;
  text-align: left;
  text-decoration: none;
  cursor: pointer;
  transition: background-color 0.12s ease, color 0.12s ease;
}

.nav-item .el-icon {
  font-size: 18px;
}

.nav-item:hover {
  background: var(--surface-3);
  color: var(--text);
}

.nav-item.active {
  background: var(--accent-soft);
  color: var(--accent-strong);
  font-weight: 600;
}

.nav-btn:hover {
  background: var(--danger-soft);
  color: var(--danger);
}

.nav-foot {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: auto;
  padding-top: 14px;
  border-top: 1px solid var(--border);
}

.nav-user {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 10px 6px;
}

.avatar {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--accent-soft);
  color: var(--accent-strong);
  font-size: 13px;
  font-weight: 600;
}

.nav-mail {
  min-width: 0;
  overflow: hidden;
  color: var(--text-2);
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
