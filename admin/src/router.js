import { createRouter, createWebHashHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getToken, getMenus, fetchMenus } from './api'

const routes = [
  { path: '/login', component: () => import('./views/Login.vue'), meta: { public: true } },
  {
    path: '/',
    component: () => import('./views/Layout.vue'),
    redirect: '/dashboard',
    children: [
      { path: 'dashboard', component: () => import('./views/Dashboard.vue'), meta: { title: '工作台' } },
      { path: 'schools', component: () => import('./views/Schools.vue'), meta: { title: '学校管理' } },
      { path: 'categories', component: () => import('./views/Categories.vue'), meta: { title: '分类管理' } },
      { path: 'products', component: () => import('./views/Products.vue'), meta: { title: '商品审核' } },
      { path: 'orders', component: () => import('./views/Orders.vue'), meta: { title: '订单管理' } },
      { path: 'refunds', component: () => import('./views/Refunds.vue'), meta: { title: '退款仲裁' } },
      { path: 'settlements', component: () => import('./views/Settlements.vue'), meta: { title: '结算管理' } },
      { path: 'wanted', component: () => import('./views/Wanted.vue'), meta: { title: '求购管理' } },
      { path: 'configs', component: () => import('./views/Configs.vue'), meta: { title: '参数配置' } },
      { path: 'logs', component: () => import('./views/Logs.vue'), meta: { title: '操作日志' } },
      { path: 'admins', component: () => import('./views/Admins.vue'), meta: { title: '管理员' } },
      { path: 'roles', component: () => import('./views/Roles.vue'), meta: { title: '角色权限' } }
    ]
  },
  { path: '/:pathMatch(.*)*', redirect: '/dashboard' }
]

const router = createRouter({
  history: createWebHashHistory(),
  routes
})

/**
 * 路由是否被 /admin/me 下发的菜单覆盖（菜单路径形如 "/admins"、"/roles"）。
 *
 * 权限来源是后端（AD03 按角色映射），前端不写死哪些页面超管专属——
 * 后端将来给校级管理员开放某个页面，这里自动跟着放行。
 * 不在菜单里的路由（如 /dashboard 这类人人可见的工作台）不做拦截。
 */
function inMenus(path) {
  return getMenus().some(m => m && m.path === path)
}

/**
 * 每个页面会话（SPA 全量加载 = 一次 JS 求值）首拉一次 /admin/me。
 * 刷新页面时模块重载、menusReady 归 false → 强制重新拉取，
 * 不会用到 localStorage 里上个登录者留下的旧菜单（缓存只用于同会话内守卫与布局共享）。
 */
let menusReady = false

/**
 * 登出/401 时重置首拉标记：下一个账号登录后守卫必须重新拉 /admin/me，
 * 否则换账号登录会复用上一个登录者已拉过的结果（menusReady 仍为 true 不重拉）。
 * api.js 的 401 分支与 Layout 的登出 handler 都会调用；router.js 单向依赖 api.js，无环。
 */
export function resetMenusReady() {
  menusReady = false
}

router.beforeEach(async to => {
  if (to.meta.public) return true
  if (!getToken()) return '/login'

  // 登录后首个导航（或首次进入 SPA）拉一次 /admin/me 判定权限；单飞防并发重复请求。
  // 首拉失败（401 已跳登录 / 网络异常按无菜单）时只拦截「确实在受控集合里」的路由，
  // 常规页面不因一次网络抖动被挡在外面。
  if (!menusReady) {
    await fetchMenus()
    menusReady = true
    // 401 场景下 api.js 已清 token 并跳登录，这里直接拦避免再渲染一次
    if (!getToken()) return '/login'
  }

  if (inMenus(to.path)) return true
  if (getMenus().length && to.path !== '/dashboard') {
    // 有菜单但不含目标页：越权（普通管理员直达 /admins、/roles 等）
    ElMessage.warning('无权限访问该页面')
    return '/dashboard'
  }
  return true
})

export default router
