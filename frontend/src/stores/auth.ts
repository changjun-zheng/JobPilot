import { defineStore } from 'pinia'

const TOKEN_KEY = 'jobpilot_token'
const EMAIL_KEY = 'jobpilot_email'

/**
 * 登录态。token 存 localStorage（刷新不丢）；email 只用于顶栏显示账号，不参与鉴权。
 */
export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem(TOKEN_KEY) as string | null,
    email: localStorage.getItem(EMAIL_KEY) as string | null,
  }),
  getters: {
    isAuthenticated: (state) => !!state.token,
  },
  actions: {
    setSession(token: string, email: string) {
      this.token = token
      this.email = email
      localStorage.setItem(TOKEN_KEY, token)
      localStorage.setItem(EMAIL_KEY, email)
    },
    clear() {
      this.token = null
      this.email = null
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(EMAIL_KEY)
    },
  },
})
