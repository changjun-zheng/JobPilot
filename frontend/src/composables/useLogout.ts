import { useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import * as authApi from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

/** 退出登录：二次确认 → 服务端撤销令牌 → 清本地登录态 → 回登录页 */
export function useLogout() {
  const router = useRouter()
  const auth = useAuthStore()

  return async function logout() {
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
      router.push({ name: 'login' })
    }
  }
}
