<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { Briefcase, DocumentChecked, OfficeBuilding, SwitchButton } from '@element-plus/icons-vue'
import { useAdminAuthStore } from '@/stores/auth'

/** 父级（移动端抽屉）用来在跳转后关闭自己 */
const emit = defineEmits<{ navigate: [] }>()

const route = useRoute()
const router = useRouter()
const auth = useAdminAuthStore()

const items = [
  { to: '/companies', label: '公司与岗位', icon: OfficeBuilding },
  { to: '/jobs', label: '平台职位', icon: Briefcase },
  { to: '/documents', label: '平台面经', icon: DocumentChecked },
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
  <nav class="side-nav" aria-label="主导航">
    <router-link
      v-for="item in items"
      :key="item.to"
      :to="item.to"
      class="nav-item"
      :class="{ active: isActive(item.to) }"
      @click="emit('navigate')"
    >
      <el-icon><component :is="item.icon" /></el-icon>
      <span>{{ item.label }}</span>
    </router-link>

    <button type="button" class="nav-item nav-btn" @click="logout">
      <el-icon><SwitchButton /></el-icon>
      <span>退出登录</span>
    </button>
  </nav>
</template>

<style scoped>
.side-nav {
  display: flex;
  flex-direction: column;
  gap: 2px;
  height: 100%;
}

.nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  height: 38px;
  padding: 0 12px;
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
  color: var(--text-3);
  font-size: 17px;
  transition: color 0.12s ease;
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

.nav-item.active .el-icon {
  color: var(--accent);
}

.nav-btn {
  margin-top: auto;
  color: var(--text-3);
}

.nav-btn:hover {
  color: var(--danger);
}

.nav-btn:hover .el-icon {
  color: var(--danger);
}
</style>
