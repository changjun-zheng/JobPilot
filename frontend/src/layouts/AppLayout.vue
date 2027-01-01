<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import {
  ChatDotRound,
  Checked,
  Collection,
  FolderOpened,
  Microphone,
  Setting,
  SwitchButton,
  User,
} from '@element-plus/icons-vue'
import * as authApi from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const navItems = [
  { index: '/chat', label: '对话', icon: ChatDotRound },
  { index: '/approvals', label: '审批中心', icon: Checked },
  { index: '/applications', label: '投递看板', icon: Collection },
  { index: '/profile', label: '求职画像', icon: User },
  { index: '/interview', label: '面试模拟', icon: Microphone },
  { index: '/knowledge', label: '知识库', icon: FolderOpened },
  { index: '/account', label: '账号', icon: Setting },
]

const currentLabel = computed(
  () => navItems.find((item) => item.index === route.path)?.label ?? '工作台',
)

async function logout() {
  try {
    await ElMessageBox.confirm('确定退出登录？', '提示', { type: 'warning' })
  } catch {
    return // 用户取消
  }
  try {
    await authApi.logout() // 服务端撤销令牌（jti 进黑名单）
  } catch {
    // 网络失败也要继续本地登出，否则用户被卡在登录态里出不去
  }
  auth.clear()
  router.push({ name: 'login' })
}
</script>

<template>
  <div class="app-shell">
    <header class="topbar">
      <div class="topbar-inner">
        <router-link to="/chat" class="brand" aria-label="JobPilot 首页">
          <span class="brand-mark-wrap">
            <img src="/logo-mark.svg" alt="" width="34" height="34" class="brand-mark" />
          </span>
          <span class="brand-name">Job<span class="brand-accent">Pilot</span></span>
        </router-link>

        <nav class="nav-pill" aria-label="主导航">
          <router-link
            v-for="item in navItems"
            :key="item.index"
            :to="item.index"
            class="nav-link"
            :class="{ active: route.path === item.index }"
          >
            <el-icon :size="15"><component :is="item.icon" /></el-icon>
            <span>{{ item.label }}</span>
          </router-link>
        </nav>

        <div class="topbar-right">
          <span class="status-pill"><i class="status-dot" aria-hidden="true"></i>Agent 在线</span>
          <div class="user-chip" :title="`当前页面：${currentLabel}`">
            <span class="avatar">JP</span>
            <span class="user-meta">
              <strong>求职者</strong>
              <span>{{ currentLabel }}</span>
            </span>
          </div>
          <el-button text class="logout-btn" :icon="SwitchButton" @click="logout">退出</el-button>
        </div>
      </div>
    </header>

    <main class="layout-main">
      <div class="page-container">
        <router-view />
      </div>
    </main>
  </div>
</template>

<style scoped>
.app-shell {
  height: 100vh;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.topbar {
  position: sticky;
  top: 0;
  z-index: 30;
  flex-shrink: 0;
  border-bottom: 1px solid rgba(226, 232, 240, 0.78);
  background: rgba(255, 255, 255, 0.82);
  backdrop-filter: blur(18px) saturate(180%);
  -webkit-backdrop-filter: blur(18px) saturate(180%);
  box-shadow: 0 8px 30px -24px rgba(15, 23, 42, 0.35);
}

.topbar-inner {
  display: flex;
  align-items: center;
  gap: 18px;
  width: 100%;
  max-width: 1360px;
  height: 66px;
  margin: 0 auto;
  padding: 0 24px;
}

.brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
  text-decoration: none;
}

.brand-mark-wrap {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: 11px;
  box-shadow: 0 8px 16px -8px rgba(37, 99, 235, 0.65);
}

.brand-mark {
  display: block;
  border-radius: 11px;
}

.brand-name {
  color: #0f172a;
  font-size: 20px;
  font-weight: 800;
  letter-spacing: -0.035em;
}

.brand-accent {
  background: linear-gradient(95deg, #2563eb 0%, #4f46e5 100%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.nav-pill {
  display: flex;
  align-items: center;
  gap: 2px;
  min-width: 0;
  padding: 4px;
  border: 1px solid rgba(226, 232, 240, 0.85);
  border-radius: 999px;
  background: rgba(241, 245, 249, 0.82);
  overflow-x: auto;
  scrollbar-width: none;
}

.nav-pill::-webkit-scrollbar {
  display: none;
}

.nav-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
  padding: 7px 12px;
  border-radius: 999px;
  color: #64748b;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.2;
  text-decoration: none;
  white-space: nowrap;
  transition: color 0.16s ease, background 0.16s ease, box-shadow 0.16s ease;
}

.nav-link:hover {
  background: rgba(255, 255, 255, 0.7);
  color: #1e293b;
}

.nav-link.active {
  background: #ffffff;
  color: #1d4ed8;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.08), 0 0 0 1px rgba(15, 23, 42, 0.04);
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-left: auto;
  flex-shrink: 0;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  border: 1px solid rgba(226, 232, 240, 0.9);
  border-radius: 999px;
  background: rgba(248, 250, 252, 0.9);
  color: #475569;
  font-size: 11.5px;
  font-weight: 600;
  white-space: nowrap;
}

.status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #10b981;
  box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.16);
}

.user-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 10px 4px 4px;
  border: 1px solid rgba(226, 232, 240, 0.9);
  border-radius: 999px;
  background: #fff;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.avatar {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: linear-gradient(145deg, #2563eb, #4f46e5);
  color: #fff;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.user-meta {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
}

.user-meta strong {
  color: #1e293b;
  font-size: 12px;
  font-weight: 600;
}

.user-meta span {
  color: #94a3b8;
  font-size: 10.5px;
}

.logout-btn {
  color: #64748b;
  font-weight: 600;
}

.logout-btn:hover {
  background: #f1f5f9;
  color: #0f172a;
}

.layout-main {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 24px 24px 22px;
  overflow-y: auto;
}

.page-container {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  width: 100%;
  max-width: 1320px;
  margin: 0 auto;
}

@media (max-width: 1180px) {
  .status-pill,
  .user-meta {
    display: none;
  }
  .user-chip {
    padding: 4px;
  }
  .nav-link {
    padding: 7px 10px;
  }
}

@media (max-width: 900px) {
  .layout-main {
    padding: 18px 16px;
  }
  .topbar-inner {
    padding: 0 16px;
    gap: 12px;
  }
}

@media (max-width: 760px) {
  .app-shell {
    height: auto;
    min-height: 100vh;
    overflow: visible;
  }
  .topbar-inner {
    flex-wrap: wrap;
    height: auto;
    padding: 10px 14px;
    gap: 10px;
  }
  .nav-pill {
    order: 3;
    width: 100%;
  }
  .layout-main {
    padding: 14px 12px 20px;
    overflow: visible;
  }
  .page-container {
    min-height: auto;
  }
}
</style>
