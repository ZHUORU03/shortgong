<script setup>
// AD36 操作日志检索（before/after JSON 可展开）
import { ref, onMounted } from 'vue'
import { get, qs } from '../api'
import { showErr } from '../err'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = ref({ page: 1, pageSize: 20, adminId: '', action: '', targetType: '', beginDate: '', endDate: '' })
const dateRange = ref([])
const expanded = ref(new Set())

async function load() {
  loading.value = true
  try {
    const q = { ...query.value }
    if (dateRange.value?.length === 2) {
      q.beginDate = dateRange.value[0]
      q.endDate = dateRange.value[1]
    }
    const data = await get('/mk/api/admin/logs' + qs(q))
    rows.value = data.list
    total.value = data.total
    expanded.value = new Set()
  } catch (e) { showErr(e) } finally { loading.value = false }
}
function fmt(v) {
  try { return JSON.stringify(JSON.parse(v), null, 2) } catch { return v || '—' }
}
onMounted(load)
</script>

<template>
  <div class="page-card">
    <div class="filter-bar">
      <el-input v-model="query.adminId" placeholder="管理员ID" clearable style="width:120px" />
      <el-input v-model="query.action" placeholder="动作，如 UPDATE_CONFIG" clearable style="width:180px" />
      <el-input v-model="query.targetType" placeholder="对象类型，如 CONFIG" clearable style="width:140px" />
      <el-date-picker v-model="dateRange" type="daterange" value-format="YYYY-MM-DD"
                      start-placeholder="开始" end-placeholder="结束" style="width:240px" />
      <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column prop="adminId" label="管理员" width="80" />
      <el-table-column prop="action" label="动作" width="150" />
      <el-table-column label="对象" width="150">
        <template #default="{ row }">{{ row.targetType }}{{ row.targetId ? '#' + row.targetId : '' }}</template>
      </el-table-column>
      <el-table-column label="变更" min-width="220">
        <template #default="{ row }">
          <el-popover trigger="click" width="420">
            <template #reference>
              <el-button link type="primary">查看前后值</el-button>
            </template>
            <div style="font-size:12px">
              <div style="font-weight:600;margin-bottom:4px">前</div>
              <pre style="white-space:pre-wrap;background:#f5f6f8;border-radius:6px;padding:8px;margin:0 0 8px">{{ fmt(row.beforeJson) }}</pre>
              <div style="font-weight:600;margin-bottom:4px">后</div>
              <pre style="white-space:pre-wrap;background:#f0f9eb;border-radius:6px;padding:8px;margin:0">{{ fmt(row.afterJson) }}</pre>
            </div>
          </el-popover>
        </template>
      </el-table-column>
      <el-table-column prop="ip" label="IP" width="130" />
      <el-table-column prop="createdAt" label="时间" width="170" />
    </el-table>
    <div class="pager">
      <el-pagination background layout="total, prev, pager, next" :total="total"
                     :current-page="query.page" :page-size="query.pageSize"
                     @current-change="p => { query.page = p; load() }" />
    </div>
  </div>
</template>
