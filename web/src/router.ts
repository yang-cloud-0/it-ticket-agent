import { createRouter, createWebHistory } from 'vue-router'
import { useAuth } from './stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', component: () => import('./views/Login.vue') },
    { path: '/my', component: () => import('./views/MyTickets.vue'), meta: { roles: ['EMPLOYEE'] } },
    { path: '/desk', component: () => import('./views/AgentDesk.vue'), meta: { roles: ['AGENT', 'ADMIN'] } },
    { path: '/:pathMatch(.*)*', redirect: '/login' },
  ],
})

// 前端路由守卫只是体验优化，真正的权限在后端校验
router.beforeEach(async (to) => {
  const auth = useAuth()
  if (!auth.user) await auth.restore()
  if (to.path === '/login') return auth.user ? (auth.isStaff ? '/desk' : '/my') : true
  if (!auth.user) return '/login'
  const roles = to.meta.roles as string[] | undefined
  if (roles && !roles.includes(auth.user.role)) return auth.isStaff ? '/desk' : '/my'
  return true
})

export default router
