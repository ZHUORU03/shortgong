<script setup>
// AD12~AD17 商品审核：列表 + 详情抽屉 + 通过/驳回/强下架/恢复
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { get, post, qs } from '../api'
import { showErr } from '../err'

const STATUS = { 0: '在售', 1: '已下架', 2: '交易中', 3: '已售出', 4: '违规下架', 5: '已删除' }
const STATUS_TYPE = { 0: 'success', 1: 'info', 2: 'warning', 3: 'info', 4: 'danger', 5: 'info' }

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = ref({ page: 1, pageSize: 20, kw: '', status: undefined })
const detail = ref(null)
const detailVisible = ref(false)
const reasonDlg = ref(false)
const reasonAction = ref('') // reject | off-shelf
const reasonRow = ref(null)
const reasonText = ref('')

async function load() {
  loading.value = true
  try {
    const data = await get('/mk/api/admin/products' + qs(query.value))
    rows.value = data.list
    total.value = data.total
  } catch (e) { showErr(e) } finally { loading.value = false }
}
function onSearch() { query.value.page = 1; load() }

async function openDetail(row) {
  try {
    const data = await get('/mk/api/admin/products/' + row.id)
    detail.value = data
    detailVisible.value = true
  } catch (e) { showErr(e) }
}
async function act(row, action) {
  if (action === 'approve' || action === 'restore') {
    await ElMessageBox.confirm(action === 'approve' ? '确认审核通过，恢复在售？' : '确认恢复上架？', '提示', { type: 'warning' })
    try {
      await post(`/mk/api/admin/products/${row.id}/${action}`)
      ElMessage.success('已操作')
      load()
    } catch (e) { showErr(e) }
    return
  }
  reasonAction.value = action
  reasonRow.value = row
  reasonText.value = ''
  reasonDlg.value = true
}
async function submitReason() {
  if (!reasonText.value.trim()) { ElMessage.warning('原因必填'); return }
  try {
    await post(`/mk/api/admin/products/${reasonRow.value.id}/${reasonAction.value}`, { reason: reasonText.value.trim() })
    ElMessage.success('已操作')
    reasonDlg.value = false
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
      <el-table-column label="商品" min-width="220">
        <template #default="{ row }">
          <div style="display:flex;align-items:center;gap:8px">
            <img v-if="row.cover_url" :src="row.cover_url" class="thumb" />
            <span>{{ row.title }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column prop="category_name" label="分类" width="100" />
      <el-table-column prop="school_name" label="学校" width="130" />
      <el-table-column prop="price" label="价格" width="90" class="num">
        <template #default="{ row }">¥{{ row.price }}</template>
      </el-table-column>
      <el-table-column label="状态" width="95">
        <template #default="{ row }">
          <el-tag :type="STATUS_TYPE[row.status]" size="small">{{ STATUS[row.status] }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="seller_nickname" label="卖家" width="110" />
      <el-table-column prop="create_time" label="发布时间" width="160" />
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button v-if="row.status === 1" link type="success" @click="act(row, 'approve')">通过</el-button>
          <el-button v-if="row.status === 0" link type="danger" @click="act(row, 'off-shelf')">下架</el-button>
          <el-button v-if="[0, 1].includes(row.status)" link type="warning" @click="act(row, 'reject')">驳回</el-button>
          <el-button v-if="[1, 4].includes(row.status)" link type="success" @click="act(row, 'restore')">恢复</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination background layout="total, prev, pager, next" :total="total"
                     :current-page="query.page" :page-size="query.pageSize"
                     @current-change="p => { query.page = p; load() }" />
    </div>

    <el-drawer v-model="detailVisible" title="商品详情" size="420px">
      <template v-if="detail">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="ID">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item label="标题">{{ detail.title }}</el-descriptions-item>
          <el-descriptions-item label="描述">{{ detail.description }}</el-descriptions-item>
          <el-descriptions-item label="价格"><span class="money">¥{{ detail.price }}</span>（原价 ¥{{ detail.orig_price }}）</el-descriptions-item>
          <el-descriptions-item label="成色">{{ detail.cond_level }}</el-descriptions-item>
          <el-descriptions-item label="交付">{{ detail.delivery_type }} {{ detail.meet_place }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ STATUS[detail.status] }} {{ detail.status_reason ? '（' + detail.status_reason + '）' : '' }}</el-descriptions-item>
          <el-descriptions-item label="卖家">{{ detail.seller_nickname }}</el-descriptions-item>
          <el-descriptions-item label="浏览/收藏">{{ detail.view_count }} / {{ detail.favorite_count }}</el-descriptions-item>
          <el-descriptions-item label="发布时间">{{ detail.create_time }}</el-descriptions-item>
        </el-descriptions>
        <div style="margin-top:12px;display:flex;gap:8px;flex-wrap:wrap">
          <el-image v-for="(u, i) in (detail.images || [])" :key="i" :src="u"
                    :preview-src-list="detail.images" fit="cover"
                    style="width:90px;height:90px;border-radius:8px" />
        </div>
      </template>
    </el-drawer>

    <el-dialog v-model="reasonDlg" width="420px" :title="reasonAction === 'reject' ? '驳回原因' : '下架原因'">
      <el-input v-model="reasonText" type="textarea" :rows="3" placeholder="原因必填，将通知卖家" />
      <template #footer>
        <el-button @click="reasonDlg = false">取消</el-button>
        <el-button type="primary" @click="submitReason">确认</el-button>
      </template>
    </el-dialog>
  </div>
</template>
