<script setup>
// AD32/AD33 参数配置：只能改既有键的值（加键走 sql/migrate）；费率键 [0,1] 前端先拦一层
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { get, put, qs } from '../api'
import { showErr } from '../err'

const loading = ref(false)
const rows = ref([])
const kw = ref('')
const dlg = ref(false)
const current = ref({ key: '', value: '', remark: '', valueType: '' })

// 只有费率是比例值（[0,1]）；mk.fee.min 是金额（如 0.50 元），不在此列
const FEE_KEYS = ['mk.fee.rate']

async function load() {
  loading.value = true
  try {
    rows.value = await get('/mk/api/admin/configs' + qs({ kw: kw.value }))
  } catch (e) { showErr(e) } finally { loading.value = false }
}
function isFee(key) { return FEE_KEYS.includes(key) }
function openEdit(row) {
  current.value = { ...row, value: row.value }
  dlg.value = true
}
async function save() {
  const { key, value, valueType } = current.value
  if (value === '' || value === null || value === undefined) {
    ElMessage.warning('值不能为空'); return
  }
  if (isFee(key)) {
    const v = Number(value)
    if (!Number.isFinite(v) || v < 0 || v > 1) {
      ElMessage.error('费率取值范围 [0,1]'); return
    }
  }
  if (valueType === 'INT' && !/^-?\d+$/.test(String(value).trim())) {
    ElMessage.error('整数类型需为数字'); return
  }
  if (valueType === 'BOOL' && !['0', '1'].includes(String(value).trim())) {
    ElMessage.error('布尔类型只接受 0 或 1'); return
  }
  try {
    await put('/mk/api/admin/configs/' + encodeURIComponent(key), { value: String(value).trim() })
    ElMessage.success('已保存')
    dlg.value = false
    load()
  } catch (e) { showErr(e) }
}
onMounted(load)
</script>

<template>
  <div class="page-card">
    <div class="filter-bar">
      <el-input v-model="kw" placeholder="参数键搜索" clearable @keyup.enter="load" style="width:240px" />
      <el-button type="primary" @click="load">查询</el-button>
      <span style="color:#909399;font-size:12px">只能修改既有键的值；新增键需走 sql/migrate/ 迁移</span>
    </div>
    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="key" label="参数键" min-width="240" />
      <el-table-column prop="value" label="当前值" min-width="160" />
      <el-table-column prop="valueType" label="类型" width="90" />
      <el-table-column prop="remark" label="说明" min-width="220" />
      <el-table-column label="操作" width="90" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">修改</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dlg" width="460px" :title="'修改参数：' + current.key">
      <el-form label-width="70px">
        <el-form-item label="当前值"><span class="num">{{ current.value }}</span></el-form-item>
        <el-form-item label="新值">
          <el-input v-model="current.value" :placeholder="isFee(current.key) ? '[0,1]，如 0.02' : ''" />
        </el-form-item>
        <el-form-item label="说明"><span style="color:#909399">{{ current.remark || '—' }}</span></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>
