<script setup>
// AD29~AD31 求购管理：列表 + 详情 + 强制下架
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { get, post, qs } from '../api'
import { showErr } from '../err'

// 与 ct_wanted.status 注释对齐：0有效 1已解决 2已过期 3已关闭 4违规下架
const STATUS = { 0: '有效', 1: '已解决', 2: '已过期', 3: '已关闭', 4: '违规下架' }
const STATUS_TYPE = { 0: 'success', 1: 'info', 2: 'info', 3: 'info', 4: 'danger' }

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = ref({ page: 1, pageSize: 20, kw: '', status: undefined })
const detail = ref(null)
const detailVisible = ref(false)
const offDlg = ref(false)
const offRow = ref(null)
const offReason = ref('')

async function load() {
  loading.value = true
  try {
    const data = await get('/mk/api/admin/wanted' + qs(query.value))
    rows.value = data.list
    total.value = data.total
  } catch (e) { showErr(e) } finally { loading.value = false }
}
function onSearch() { query.value.page = 1; load() }
async function openDetail(row) {
  try {
    detail.value = await get('/mk/api/admin/wanted/' + row.id)
    detailVisible.value = true
  } catch (e) { showErr(e) }
}
function openOffShelf(row) {
  offRow.value = row
  offReason.value = ''
  offDlg.value = true
}
async function submitOffShelf() {
  if (!offReason.value.trim()) { ElMessage.warning('原因必填'); return }
  try {
    await post(`/mk/api/admin/wanted/${offRow.value.id}/off-shelf`, { reason: offReason.value.trim() })
    ElMessage.success('已下架')
    offDlg.value = false
    detailVisible.value = false
    load()
  } catch (e) { showErr(e) }
}
onMounted(load)
</script>

<template>
  <div class="page-card">
    <div class="filter-bar">
      <el-input v-model="query.kw" placeholder="标题关键字" clearable @keyup.enter="onSearch" />
      <el-select v-model="query.status" placeholder="状态" clearable style="width:130px">
        <el-option v-for="(label, val) in STATUS" :key="val" :value="Number(val)" :label="label" />
      </el-select>
      <el-button type="primary" @click="onSearch">查询</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
      <el-table-column label="预算" width="140" class="num">
        <template #default="{ row }">¥{{ row.budget_min }} ~ ¥{{ row.budget_max }}</template>
      </el-table-column>
      <el-table-column prop="category_name" label="分类" width="100" />
      <el-table-column prop="school_name" label="学校" width="130" />
      <el-table-column prop="publisher_nickname" label="发布人" width="100" />
      <el-table-column label="状态" width="95">
        <template #default="{ row }">
          <el-tag :type="STATUS_TYPE[row.status]" size="small">{{ STATUS[row.status] }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="view_count" label="浏览" width="70" />
      <el-table-column prop="create_time" label="发布时间" width="160" />
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button v-if="row.status === 0" link type="danger" @click="openOffShelf(row)">下架</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination background layout="total, prev, pager, next" :total="total"
                     :current-page="query.page" :page-size="query.pageSize"
                     @current-change="p => { query.page = p; load() }" />
    </div>

    <el-drawer v-model="detailVisible" title="求购详情" size="380px">
      <el-descriptions v-if="detail" :column="1" border size="small">
        <el-descriptions-item label="标题">{{ detail.title }}</el-descriptions-item>
        <el-descriptions-item label="描述">{{ detail.description }}</el-descriptions-item>
        <el-descriptions-item label="预算">¥{{ detail.budget_min }} ~ ¥{{ detail.budget_max }}</el-descriptions-item>
        <el-descriptions-item label="分类">{{ detail.category_name }}</el-descriptions-item>
        <el-descriptions-item label="发布人">{{ detail.publisher_nickname }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ STATUS[detail.status] }}</el-descriptions-item>
        <el-descriptions-item label="浏览/联系">{{ detail.view_count }} / {{ detail.contact_count }}</el-descriptions-item>
        <el-descriptions-item label="有效期至">{{ detail.expire_time }}</el-descriptions-item>
        <el-descriptions-item label="发布时间">{{ detail.create_time }}</el-descriptions-item>
      </el-descriptions>
      <div v-if="detail && detail.status === 0" style="margin-top:14px">
        <el-button type="danger" @click="openOffShelf(detail)">强制下架</el-button>
      </div>
    </el-drawer>

    <el-dialog v-model="offDlg" width="420px" title="强制下架原因">
      <el-input v-model="offReason" type="textarea" :rows="3" placeholder="原因必填" />
      <template #footer>
        <el-button @click="offDlg = false">取消</el-button>
        <el-button type="danger" @click="submitOffShelf">确认下架</el-button>
      </template>
    </el-dialog>
  </div>
</template>
