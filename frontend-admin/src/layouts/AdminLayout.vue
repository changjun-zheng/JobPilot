<script setup lang="ts">
import { ref } from 'vue'
import { Menu } from '@element-plus/icons-vue'
import AdminNav from '@/components/AdminNav.vue'

const drawerOpen = ref(false)
</script>

<template>
  <div class="shell">
    <header class="topbar">
      <div class="topbar-inner">
        <router-link class="brand" to="/companies">
          <img class="brand-mark" src="/brand/favicon-64x64.png" alt="" width="28" height="28" />
          <span class="brand-name">Job<b>Pilot</b></span>
          <span class="admin-tag">管理后台</span>
        </router-link>

        <button type="button" class="menu-btn" aria-label="菜单" @click="drawerOpen = true">
          <el-icon><Menu /></el-icon>
          <span>菜单</span>
        </button>
      </div>
    </header>

    <div class="body">
      <aside class="sidebar">
        <AdminNav />
      </aside>

      <main class="main">
        <div class="container">
          <router-view />
        </div>
      </main>
    </div>

    <el-drawer v-model="drawerOpen" direction="ltr" size="264px" :with-header="false">
      <AdminNav @navigate="drawerOpen = false" />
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
  justify-content: space-between;
  height: 56px;
  padding: 0 24px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--text);
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.01em;
  text-decoration: none;
}

.brand-mark {
  display: block;
  width: 28px;
  height: 28px;
}

.brand-name b {
  color: var(--accent);
  font-weight: 700;
}

/* 管理端与用户端的区分只靠这一枚中性标签，不另起一套颜色 */
.admin-tag {
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--surface-3);
  color: var(--text-2);
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0;
}

.menu-btn {
  display: none;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 12px;
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--surface);
  color: var(--text-2);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.12s ease, color 0.12s ease;
}

.menu-btn:hover {
  background: var(--surface-2);
  color: var(--text);
}

/* ── 主体 ─────────────────────────────────────────────── */

.body {
  display: grid;
  flex: 1;
  grid-template-columns: 224px minmax(0, 1fr);
  min-height: 0;
}

.sidebar {
  padding: 16px 12px;
  border-right: 1px solid var(--border);
  background: var(--surface);
}

.main {
  min-width: 0;
}

.container {
  max-width: 1280px;
  margin: 0 auto;
  padding: 28px 32px 48px;
}

/* 侧栏收起后导航进抽屉 */
@media (max-width: 900px) {
  .topbar-inner {
    padding: 0 16px;
  }

  /* 侧栏只是 display:none 时，224px 的轨道还在，内容区会被挤成一条窄缝 */
  .body {
    grid-template-columns: minmax(0, 1fr);
  }

  .sidebar {
    display: none;
  }

  .menu-btn {
    display: inline-flex;
  }

  .container {
    padding: 20px 16px 40px;
  }
}
</style>
