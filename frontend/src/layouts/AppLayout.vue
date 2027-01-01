<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, ChatDotRound, Menu } from '@element-plus/icons-vue'
import NavMenu from '@/components/NavMenu.vue'
import { useLogout } from '@/composables/useLogout'
import { NAV_ITEMS } from '@/nav'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const logout = useLogout()

const drawerOpen = ref(false)

/** 对话页自己占满一屏，不显示页脚与悬浮入口 */
const isChat = computed(() => route.path === '/chat')
/** 面试页的线程同样占满一屏，且面试中不需要助手入口；顶栏随时能回到对话 */
const showFab = computed(() => !isChat.value && !route.path.startsWith('/interview'))
const initial = computed(() => auth.email?.trim().charAt(0).toUpperCase() || '我')
const year = new Date().getFullYear()

const FOOTER_GROUPS = [
  {
    title: '工作区',
    links: [
      { to: '/chat', label: '对话' },
      { to: '/jobs', label: '找岗位' },
      { to: '/match', label: '岗位匹配' },
      { to: '/applications', label: '投递看板' },
      { to: '/approvals', label: '审批中心' },
    ],
  },
  {
    title: '求职准备',
    links: [
      { to: '/profile', label: '求职画像' },
      { to: '/interview', label: '面试模拟' },
      { to: '/knowledge', label: '知识库' },
    ],
  },
  {
    title: '账户',
    links: [
      { to: '/memories', label: '长期记忆' },
      { to: '/account', label: '账号与用量' },
    ],
  },
]

function onAccountCommand(command: string) {
  if (command === 'account') {
    router.push({ name: 'account' })
  } else if (command === 'logout') {
    void logout()
  }
}
</script>

<template>
  <div class="shell">
    <header class="topbar">
      <div class="topbar-inner">
        <router-link to="/chat" class="brand" aria-label="JobPilot 首页">
          <img class="brand-mark" src="/brand/jobpilot-icon-68.png" alt="" width="32" height="32" />
          <span class="brand-name">Job<b>Pilot</b></span>
        </router-link>

        <nav class="nav-pill" aria-label="主导航">
          <router-link
            v-for="item in NAV_ITEMS"
            :key="item.to"
            :to="item.to"
            class="nav-item"
            :class="{ active: route.path === item.to }"
          >
            <span>{{ item.label }}</span>
          </router-link>
        </nav>

        <div class="topbar-right">
          <el-dropdown trigger="click" @command="onAccountCommand">
            <button type="button" class="account-btn" aria-label="账号菜单">
              <span class="avatar">{{ initial }}</span>
              <span v-if="auth.email" class="account-mail">{{ auth.email }}</span>
              <el-icon class="account-caret"><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="account">账号与用量</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <button type="button" class="menu-btn" aria-label="菜单" @click="drawerOpen = true">
            <el-icon><Menu /></el-icon>
            <span>菜单</span>
          </button>
        </div>
      </div>
    </header>

    <main class="main" :class="{ 'is-chat': isChat }">
      <div class="container">
        <router-view />
      </div>
    </main>

    <footer v-if="!isChat" class="site-footer">
      <div class="footer-inner">
        <div class="footer-brand">
          <router-link to="/chat" class="brand" aria-label="JobPilot 首页">
            <img class="brand-mark" src="/brand/jobpilot-icon-68.png" alt="" width="32" height="32" />
            <span class="brand-name">Job<b>Pilot</b></span>
          </router-link>
          <p class="footer-tagline">简历、岗位、面试与投递，都在一个地方</p>
        </div>
        <nav v-for="group in FOOTER_GROUPS" :key="group.title" class="footer-nav" :aria-label="group.title">
          <h2>{{ group.title }}</h2>
          <ul>
            <li v-for="link in group.links" :key="link.to">
              <router-link :to="link.to">{{ link.label }}</router-link>
            </li>
          </ul>
        </nav>
      </div>
      <div class="footer-bottom">
        <span>© {{ year }} JobPilot · 求职流程的个人 Copilot</span>
      </div>
    </footer>

    <router-link v-if="showFab" to="/chat" class="fab" aria-label="打开求职助手">
      <el-icon><ChatDotRound /></el-icon>
      <span>求职助手</span>
    </router-link>

    <el-drawer v-model="drawerOpen" direction="ltr" size="272px" :with-header="false">
      <NavMenu @navigate="drawerOpen = false" />
    </el-drawer>
  </div>
</template>

<style scoped>
.shell {
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  background: var(--bg);
}

/* ── 顶栏 ─────────────────────────────────────────────── */

.topbar {
  position: sticky;
  top: 0;
  z-index: 30;
  border-bottom: 1px solid var(--border);
  background: var(--surface);
}

.topbar-inner {
  display: flex;
  align-items: center;
  gap: 24px;
  max-width: 1280px;
  height: 64px;
  margin: 0 auto;
  padding: 0 32px;
}

.brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
  color: var(--text);
  font-size: 19px;
  font-weight: 700;
  letter-spacing: -0.02em;
  text-decoration: none;
}

.brand-mark {
  display: block;
  width: 32px;
  height: 32px;
}

.brand-name b {
  color: var(--accent);
  font-weight: 700;
}

/* 胶囊导航：整条浅灰底，当前项白底 + 品牌蓝文字 */
.nav-pill {
  display: flex;
  align-items: center;
  gap: 2px;
  min-width: 0;
  padding: 4px;
  border-radius: 999px;
  background: var(--surface-3);
}

/* 胶囊导航只放文字（十项带图标放不下）；图标留给抽屉 */
.nav-item {
  display: inline-flex;
  align-items: center;
  height: 34px;
  padding: 0 11px;
  border-radius: 999px;
  color: var(--text-2);
  font-size: 13.5px;
  font-weight: 500;
  text-decoration: none;
  white-space: nowrap;
  transition: color 0.12s ease, background-color 0.12s ease, box-shadow 0.12s ease;
}

.nav-item:hover {
  color: var(--text);
}

.nav-item.active {
  background: var(--surface);
  color: var(--accent-strong);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.08), 0 0 0 1px rgba(15, 23, 42, 0.04);
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}

.account-btn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 38px;
  padding: 0 10px 0 5px;
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--surface);
  color: var(--text-2);
  font-size: 13px;
  cursor: pointer;
  transition: border-color 0.12s ease, background-color 0.12s ease;
}

.account-btn:hover {
  border-color: var(--border-strong);
  background: var(--surface-2);
}

.avatar {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--accent-soft);
  color: var(--accent-strong);
  font-size: 13px;
  font-weight: 600;
}

.account-mail {
  max-width: 170px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.account-caret {
  color: var(--text-3);
  font-size: 12px;
}

.menu-btn {
  display: none;
  align-items: center;
  gap: 6px;
  height: 38px;
  padding: 0 12px;
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--surface);
  color: var(--text-2);
  font-size: 13px;
  cursor: pointer;
  transition: border-color 0.12s ease, background-color 0.12s ease;
}

.menu-btn:hover {
  border-color: var(--border-strong);
  background: var(--surface-2);
}

/* ── 内容区 ───────────────────────────────────────────── */

.main {
  flex: 1;
  min-width: 0;
}

.container {
  max-width: 1280px;
  margin: 0 auto;
  padding: 0 32px;
}

/* 对话页：一屏高，底部留给输入框 */
.main.is-chat .container {
  height: calc(100vh - 64px);
  padding-top: 16px;
  padding-bottom: 16px;
}

/* ── 页脚 ─────────────────────────────────────────────── */

.site-footer {
  border-top: 1px solid #1e293b;
  background: #0f172a;
}

.footer-inner {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto auto auto;
  gap: 56px;
  max-width: 1280px;
  margin: 0 auto;
  padding: 40px 32px 28px;
}

.footer-brand .brand {
  color: #f8fafc;
}

.footer-brand .brand-name b {
  color: #60a5fa;
}

.footer-tagline {
  margin-top: 12px;
  color: #94a3b8;
  font-size: 13px;
  line-height: 1.7;
}

.footer-nav h2 {
  margin-bottom: 12px;
  color: #e2e8f0;
  font-size: 12.5px;
  font-weight: 600;
}

.footer-nav ul {
  display: grid;
  gap: 9px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.footer-nav a {
  color: #cbd5e1;
  font-size: 13px;
  text-decoration: none;
  transition: color 0.12s ease;
}

.footer-nav a:hover {
  color: #fff;
}

.footer-bottom {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 24px;
  max-width: 1280px;
  margin: 0 auto;
  padding: 18px 32px 24px;
  border-top: 1px solid rgba(148, 163, 184, 0.18);
  color: #94a3b8;
  font-size: 12px;
}

/* ── 悬浮助手入口 ─────────────────────────────────────── */

.fab {
  position: fixed;
  right: 24px;
  bottom: 24px;
  z-index: 20;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 46px;
  padding: 0 18px 0 16px;
  border-radius: 999px;
  background: var(--primary);
  color: #fff;
  font-size: 13.5px;
  font-weight: 600;
  text-decoration: none;
  box-shadow: 0 10px 24px -6px rgba(37, 99, 235, 0.5), 0 0 0 4px rgba(255, 255, 255, 0.92);
  transition: background-color 0.14s ease, transform 0.14s ease;
}

.fab:hover {
  background: var(--primary-hover);
  transform: translateY(-1px);
}

.fab .el-icon {
  font-size: 18px;
}

/* ── 窄屏 ─────────────────────────────────────────────── */

@media (max-width: 1320px) {
  .account-mail {
    display: none;
  }

  .account-btn {
    padding: 0 8px 0 5px;
  }
}

@media (max-width: 1180px) {
  .topbar-inner,
  .container,
  .footer-inner,
  .footer-bottom {
    padding-right: 24px;
    padding-left: 24px;
  }
}

/* 右下角悬浮入口会盖到页脚最右一列，宽屏下给页脚留出位置 */
@media (min-width: 721px) {
  .footer-inner,
  .footer-bottom {
    padding-right: 150px;
  }
}

/* 顶栏放不下十项时收起胶囊导航，改用抽屉 */
@media (max-width: 1100px) {
  .nav-pill {
    display: none;
  }

  .menu-btn {
    display: inline-flex;
  }

  .main.is-chat .container {
    height: auto;
    padding: 0;
  }
}

@media (max-width: 720px) {
  .topbar-inner {
    gap: 12px;
    height: 56px;
    padding: 0 16px;
  }

  .brand {
    font-size: 17px;
  }

  .brand-mark {
    width: 28px;
    height: 28px;
  }

  .container {
    padding: 0 16px;
  }

  .footer-inner {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 28px 24px;
    padding: 28px 16px 20px;
  }

  .footer-brand {
    grid-column: span 2;
  }

  /* 底部给悬浮入口留出位置 */
  .footer-bottom {
    padding: 16px 16px 88px;
  }

  .fab {
    right: 16px;
    bottom: 16px;
    justify-content: center;
    width: 48px;
    height: 48px;
    padding: 0;
  }

  .fab span {
    display: none;
  }
}
</style>
