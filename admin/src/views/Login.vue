<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { post, setToken, fetchMenus } from '../api'

const router = useRouter()
const username = ref('')
const password = ref('')
const loading = ref(false)

async function onLogin() {
  if (!username.value || !password.value) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const data = await post('/mk/api/admin/login', {
      username: username.value.trim(),
      password: password.value
    })
    setToken(data.token)
    // 登录即缓存菜单：跳转 /dashboard 前守卫就能判定权限，不用等布局页首拉
    await fetchMenus()
    ElMessage.success('登录成功')
    router.push('/dashboard')
  } catch (e) {
    ElMessage.error(e?.msg === '账号已锁定，请稍后再试' ? e.msg : (e?.msg || e?.message || '登录失败'))
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-wrap">
    <div class="login-card">
      <h1>校园集市 · 管理后台</h1>
      <div class="sub">Campus Market Admin</div>
      <el-form @keyup.enter="onLogin">
        <el-form-item>
          <el-input v-model="username" placeholder="用户名" size="large" :prefix-icon="'User'" />
        </el-form-item>
        <el-form-item>
          <el-input v-model="password" type="password" placeholder="密码" size="large" show-password :prefix-icon="'Lock'" />
        </el-form-item>
        <el-button type="primary" size="large" style="width:100%;background:var(--mk-primary);border-color:var(--mk-primary)"
                   :loading="loading" @click="onLogin">登 录</el-button>
      </el-form>
      <div style="margin-top:14px;color:#c0c4cc;font-size:12px;text-align:center">连续输错 5 次将锁定 15 分钟</div>
    </div>
  </div>
</template>
