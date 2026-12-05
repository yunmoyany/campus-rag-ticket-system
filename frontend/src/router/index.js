import { createRouter, createWebHistory } from 'vue-router'
import { auth, initialize } from '../auth'

// 角色首页：管理员落地到管理控制台，学生/游客落地到工作区问答
export function homeFor(user) {
  return user?.role === 'ADMIN' ? '/admin' : '/workspace'
}

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: { render: () => null } },
    { path: '/login', component: () => import('../views/LoginView.vue'), meta: { title: '登录' } },
    { path: '/workspace', component: () => import('../views/WorkspaceView.vue'), meta: { title: '智能问答', public: true } },
    { path: '/admin', component: () => import('../views/AdminWorkspace.vue'), meta: { title: '管理控制台', admin: true } },
    { path: '/:pathMatch(.*)*', redirect: '/' }
  ]
})

router.beforeEach(async to => {
  // meta.public 的路由对游客开放（当前只有智能问答）；其余路由必须登录。
  const openToGuest = to.meta.public === true
  try { await initialize() } catch { if (to.path !== '/login' && !openToGuest) return '/login' }
  if (to.path === '/') return homeFor(auth.user)
  if (!auth.user && to.path !== '/login' && !openToGuest) return { path: '/login', query: { redirect: to.fullPath } }
  if (auth.user && to.path === '/login') {
    const redirect = to.query.redirect
    if (typeof redirect === 'string' && redirect.startsWith('/') && !redirect.startsWith('//')) return redirect
    return homeFor(auth.user)
  }
  if (to.meta.admin && auth.user?.role !== 'ADMIN') return homeFor(auth.user)
})

router.afterEach(to => { document.title = (to.meta.title || '校园服务') + ' · 知校园' })

export default router
