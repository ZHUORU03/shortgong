<script setup>
// AD40/AD41 角色权限：permJson 整组替换（多行每行一个权限码，支持 product:* / product:approve）
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { get, put } from '../api'
import { showErr } from '../err'

const rows = ref([])
const dlg = ref(false)
const editing = ref(null)
const permText = ref('')

function safeParse(s) {
  try { return JSON.parse(s || '[]') } catch { return [] }
}

async function load() {
  try { rows.value = await get('/mk/api/admin/roles') } catch (e) { showErr(e) }
}
function openEdit(row) {
  editing.value = row
  try {
    const arr = JSON.parse(row.permJson || '[]')
    permText.value = arr.join('\n')
  } catch { permText.value = row.permJson || '' }
  dlg.value = true
}
async function save() {
  const lines = permText.value.split('\n').map(s => s.trim()).filter(Boolean)
  if (!lines.length) { ElMessage.warning('至少一个权限码'); return }
  try {
    JSON.stringify(lines)
  } catch {
    ElMessage.error('权限码解析失败'); return
  }
  try {
    await put('/mk/api/admin/roles/' + editing.value.id, { permJson: JSON.stringify(lines) })
    ElMessage.success('已保存')
    dlg.value = false
    load()
  } catch (e) { showErr(e) }
}
onMounted(load)
</script>

<template>
  <div class="page-card">
    <el-alert type="info" :closable="false" show-icon
              title="权限码规则：* 全权；模块:* 模块全权；module:action 精确匹配。模块：school/category/product/order/refund/settlement/wanted/config/log/admin/role/dashboard/report" />
    <el-table :data="rows" stripe style="margin-top:14px">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="code" label="角色码" width="140" />
      <el-table-column prop="name" label="角色名" width="140" />
      <el-table-column label="权限码" min-width="300">
        <template #default="{ row }">
          <el-tag v-for="p in safeParse(row.permJson)" :key="p" size="small" style="margin:2px 4px 2px 0">{{ p }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="90" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dlg" :title="'编辑权限：' + editing?.name" width="460px">
      <el-input v-model="permText" type="textarea" :rows="8" placeholder="每行一个权限码，如 product:*" />
      <template #footer>
        <el-button @click="dlg = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>
