<script setup lang="ts">
import { ref } from 'vue'
import AdminNav from '@/components/AdminNav.vue'

const drawerOpen = ref(false)
</script>

<template>
  <div class="shell">
    <aside class="sidebar">
      <AdminNav />
    </aside>

    <header class="mobile-bar">
      <div class="mobile-brand">
        <img src="/brand/favicon-64x64.png" alt="" width="26" height="26" />
        <span>Job<b>Pilot</b></span>
        <span class="admin-tag">管理后台</span>
      </div>
      <button type="button" class="menu-btn" @click="drawerOpen = true">菜单</button>
    </header>

    <main class="main">
      <div class="sheet">
        <router-view />
      </div>
    </main>

    <el-drawer v-model="drawerOpen" direction="ltr" size="256px" :with-header="false">
      <AdminNav @navigate="drawerOpen = false" />
    </el-drawer>
  </div>
</template>

<style scoped>
.shell {
  display: grid;
  grid-template-columns: 232px minmax(0, 1fr);
  height: 100vh;
  background: var(--bg);
}

.sidebar {
  min-height: 0;
  padding: 14px 12px;
  border-right: 1px solid var(--border);
  overflow-y: auto;
}

.main {
  display: flex;
  min-width: 0;
  min-height: 0;
  padding: 8px 8px 8px 0;
}

.sheet {
  flex: 1;
  min-width: 0;
  min-height: 0;
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--surface);
  overflow-y: auto;
}

.mobile-bar {
  display: none;
}

.mobile-brand {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
}

.mobile-brand img {
  display: block;
}

.mobile-brand b {
  color: var(--accent);
  font-weight: 600;
}

.admin-tag {
  padding: 2px 6px;
  border: 1px solid #ecd9b8;
  border-radius: 5px;
  background: #fdf7ec;
  color: #a15c07;
  font-size: 11px;
  font-weight: 500;
}

.menu-btn {
  height: 32px;
  padding: 0 12px;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius);
  background: var(--surface);
  color: var(--text);
  font-size: 13px;
  cursor: pointer;
}

.menu-btn:hover {
  background: var(--surface-2);
}

@media (max-width: 900px) {
  .shell {
    display: flex;
    flex-direction: column;
    height: auto;
    min-height: 100vh;
  }

  .sidebar {
    display: none;
  }

  .mobile-bar {
    position: sticky;
    top: 0;
    z-index: 20;
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 10px 16px;
    border-bottom: 1px solid var(--border);
    background: var(--surface);
  }

  .main {
    flex: 1;
    padding: 0;
  }

  .sheet {
    border: none;
    border-radius: 0;
  }
}
</style>
