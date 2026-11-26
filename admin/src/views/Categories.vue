<script setup>
// AD08~AD11 分类 CRUD
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { get, post, put, del } from '../api'
import { showErr } from '../err'

const rows = ref([])
const dlg = ref(false)
const editingId = ref(null)
const form = ref({})

async function load() {
  try {
    rows.value = await get('/mk/api/admin/categories')
  } catch (e) { showErr(e) }
}
function openCreate() {
  editingId.value = null
  form.value = { name: '', icon: '', sort: 0 }
  dlg.value = true
}
function openEdit(row) {
  editingId.value = row.id
  form.value = { name: row.name, icon: row.icon, sort: row.sort, status: row.status }
  dlg.value = true
}
async function save() {
  if (!form.value.name) { ElMessage.warning('分类名必填'); return }
  try {
    if (editingId.value) {
      await put('/mk/api/admin/categories/' + editingId.value, form.value)
    } else {
      await post('/mk/api/admin/categories', form.value)
    }
    ElMessage.success('已保存')
    dlg.value = false
    load()
  } catch (e) { showErr(e) }
}
async function remove(row) {
  await ElMessageBox.confirm(`删除分类「${row.name}」？有商品时只能停用。`, '提示', { type: 'warning' })
  try {
    await del('/mk/api/admin/categories/' + row.id)
    ElMessage.success('已删除')
    load()
  } catch (e) { showErr(e) }
}
onMounted(load)
</script>

<template>
  <div class="page-card">
    <div class="filter-bar">
      <el-button type="primary" @click="openCreate">新增分类</el-button>
    </div>
    <el-table :data="rows" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="name" label="分类名" min-width="140" />
      <el-table-column prop="icon" label="图标" min-width="120" />
      <el-table-column prop="sort" label="排序" width="80" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small">{{ row.status === 0 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="onSaleCount" label="在售商品数" width="110" />
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dlg" :title="editingId ? '编辑分类' : '新增分类'" width="420px">
      <el-form label-width="80px">
        <el-form-item label="分类名" required><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="图标"><el-input v-model="form.icon" placeholder="图标 URL 或标识" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="form.sort" :min="0" /></el-form-item>
        <el-form-item v-if="editingId" label="状态">
          <el-radio-group v-model="form.status">
            <el-radio :value="0">启用</el-radio><el-radio :value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>
