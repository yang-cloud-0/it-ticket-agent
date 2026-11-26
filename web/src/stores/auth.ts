import { defineStore } from 'pinia'
import { api } from '../api'
import { TOKEN_KEY } from '../api/http'
import type { LoginUser } from '../api/types'

export const useAuth = defineStore('auth', {
  state: () => ({ user: null as LoginUser | null }),
  getters: {
    token: () => localStorage.getItem(TOKEN_KEY),
    isStaff: (s) => s.user?.role === 'AGENT' || s.user?.role === 'ADMIN',
  },
  actions: {
    async login(username: string, password: string) {
      const r = await api.login(username, password)
      localStorage.setItem(TOKEN_KEY, r.token)
      this.user = r.user
    },
    async restore() {
      if (!localStorage.getItem(TOKEN_KEY)) return
      try {
        this.user = await api.me()
      } catch {
        this.user = null
      }
    },
    logout() {
      localStorage.removeItem(TOKEN_KEY)
      this.user = null
    },
  },
})
