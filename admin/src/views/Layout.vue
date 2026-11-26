<script setup>
// Layout：侧边菜单来自 AD03（按角色下发），路由 meta.title 做页签标题
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { get, post, getToken, getMenus, setMenus, fetchMenus, clearToken } from '../api'
import { resetMenusReady } from '../router'

const route = useRoute()
const router = useRouter()
const menus = ref(getMenus())
const adminName = ref('')
const roleName = ref('')

onMounted(async () => {
  try {
    // 路由守卫在导航前已首拉过（fetchMenus 单飞）；这里命中缓存则不重复请求，
    // 缓存为空才拉一次——保证侧边栏与守卫看到的是同一份菜单
    if (getMenus().length) {
      menus.value = getMenus()
    }
    const data = await fetchMenus()
    menus.value = data && data.length ? data : menus.value
  } catch {
    // 401 已在 api.js 统一跳登录
  }
  try {
    const data = await get('/mk/api/admin/me')
    adminName.value = data.admin?.realName || data.admin?.username || ''
    roleName.value = data.admin?.roleCode || ''
  } catch {
    // 401 已在 api.js 统一跳登录
  }
})

async function onLogout() {
  await ElMessageBox.confirm('确定退出登录？', '提示', { type: 'warning' })
  try { await post('/mk/api/admin/logout') } catch { /* 已退出即达成目的 */ }
  localStorage.removeItem('mk_admin_token')
  setMenus([]) // 菜单缓存与 token 同步清，防止下一个登录者读到上一个的菜单
  resetMenusReady() // 首拉标记一并重置：下一个账号登录时守卫重新拉 /admin/me
  router.push('/login')
}
</script>

<template>
  <el-container class="layout">
    <el-aside class="aside">
      <div class="logo"><span class="dot"></span>校园集市管理台</div>
      <el-menu :default-active="route.path" router background-color="transparent" text-color="#cfd0d8"
               active-text-color="#ffffff">
        <el-menu-item v-for="m in menus" :key="m.key" :index="m.path">
          <span>{{ m.name }}</span>
        </el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <div style="font-weight:600">{{ route.meta.title }}</div>
        <div style="display:flex;align-items:center;gap:12px">
          <span style="color:#909399">{{ adminName }}（{{ roleName }}）</span>
          <el-button link type="danger" @click="onLogout">退出</el-button>
        </div>
      </el-header>
      <el-main class="main">
        <router-view v-if="getToken()" />
      </el-main>
    </el-container>
  </el-container>
</template>
