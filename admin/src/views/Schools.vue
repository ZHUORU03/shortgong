<script setup>
// AD04~AD07 学校 CRUD
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { get, post, put, del, qs } from '../api'
import { showErr } from '../err'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = ref({ page: 1, pageSize: 20, kw: '', status: undefined })
const dlg = ref(false)
const editingId = ref(null)
const form = ref({})

async function load() {
  loading.value = true
  try {
    const data = await get('/mk/api/admin/schools' + qs(query.value))
    rows.value = data.list
    total.value = data.total
  } catch (e) { showErr(e) } finally { loading.value = false }
}
function onSearch() { query.value.page = 1; load() }

function openCreate() {
  editingId.value = null
  form.value = { name: '', shortName: '', province: '', city: '', pinyin: '', sort: 0, isHot: 0 }
  dlg.value = true
}
function openEdit(row) {
  editingId.value = row.id
  form.value = {
    name: row.name, shortName: row.shortName, province: row.province,
    city: row.city, pinyin: row.pinyin, sort: row.sort, isHot: row.isHot ? 1 : 0,
    status: row.status
  }
  dlg.value = true
}
async function save() {
  if (!form.value.name || !form.value.province) {
    ElMessage.warning('学校名称与省份必填')
    return
  }
  try {
    if (editingId.value) {
      await put('/mk/api/admin/schools/' + editingId.value, form.value)
    } else {
      await post('/mk/api/admin/schools', form.value)
    }
    ElMessage.success('已保存')
    dlg.value = false
    load()
  } catch (e) { showErr(e) }
}
async function remove(row) {
  await ElMessageBox.confirm(`删除学校「${row.name}」？有关联数据时只能停用。`, '提示', { type: 'warning' })
  try {
    await del('/mk/api/admin/schools/' + row.id)
    ElMessage.success('已删除')
    load()
  } catch (e) { showErr(e) }
}
onMounted(load)
</script>

<template>
  <div class="page-card">
    <div class="filter-bar">
      <el-input v-model="query.kw" placeholder="名称/拼音" clearable @keyup.enter="onSearch" />
      <el-select v-model="query.status" placeholder="状态" clearable>
        <el-option :value="0" label="正常" /><el-option :value="1" label="停用" />
      </el-select>
      <el-button type="primary" @click="onSearch">查询</el-button>
      <el-button @click="openCreate">新增学校</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="name" label="学校" min-width="180" />
      <el-table-column prop="shortName" label="简称" width="110" />
      <el-table-column label="省市" width="150">
        <template #default="{ row }">{{ row.province }} {{ row.city }}</template>
      </el-table-column>
      <el-table-column prop="sort" label="排序" width="70" />
      <el-table-column label="热门" width="70">
        <template #default="{ row }">
          <el-tag v-if="row.isHot" size="small" type="danger">热</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small">{{ row.status === 0 ? '正常' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="userCount" label="用户数" width="80" />
      <el-table-column prop="productCount" label="商品数" width="80" />
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination background layout="total, prev, pager, next" :total="total"
                     :current-page="query.page" :page-size="query.pageSize"
                     @current-change="p => { query.page = p; load() }" />
    </div>

    <el-dialog v-model="dlg" :title="editingId ? '编辑学校' : '新增学校'" width="480px">
      <el-form label-width="80px">
        <el-form-item label="名称" required><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="简称"><el-input v-model="form.shortName" /></el-form-item>
        <el-form-item label="省份" required><el-input v-model="form.province" /></el-form-item>
        <el-form-item label="城市"><el-input v-model="form.city" /></el-form-item>
        <el-form-item label="拼音"><el-input v-model="form.pinyin" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="form.sort" :min="0" /></el-form-item>
        <el-form-item label="热门">
          <el-switch v-model="form.isHot" :active-value="1" :inactive-value="0" />
        </el-form-item>
        <el-form-item v-if="editingId" label="状态">
          <el-radio-group v-model="form.status">
            <el-radio :value="0">正常</el-radio><el-radio :value="1">停用</el-radio>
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
