<script setup>
// AD18~AD21 订单管理：列表 + 标记异常 + CSV 导出
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { get, getToken, post, qs } from '../api'
import { showErr } from '../err'

const TRADE_STATUS = { 0: '待支付', 1: '待交付', 2: '待确认', 3: '已完成', 4: '已取消', 5: '退款中', 6: '已退款', 7: '已关闭' }
const STATUS_TYPE = { 0: 'warning', 1: 'primary', 2: 'primary', 3: 'success', 4: 'info', 5: 'danger', 6: 'info', 7: 'info' }

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = ref({ page: 1, pageSize: 20, orderNo: '', status: undefined, beginDate: '', endDate: '' })
const dateRange = ref([])
const remarkDlg = ref(false)
const remarkRow = ref(null)
const remarkText = ref('')

async function load() {
  loading.value = true
  try {
    const q = { ...query.value }
    if (dateRange.value?.length === 2) {
      q.beginDate = dateRange.value[0]
      q.endDate = dateRange.value[1]
    }
    const data = await get('/mk/api/admin/orders' + qs(q))
    rows.value = data.list
    total.value = data.total
  } catch (e) { showErr(e) } finally { loading.value = false }
}
function onSearch() { query.value.page = 1; load() }

function exportCsv() {
  // 带 token 下载：fetch blob 触发浏览器保存
  const headers = { Authorization: 'Bearer ' + getToken() }
  fetch('/mk/api/admin/orders/export', { headers })
    .then(r => {
      if (!r.ok) throw new Error('导出失败 HTTP ' + r.status)
      return r.blob()
    })
    .then(blob => {
      const a = document.createElement('a')
      a.href = URL.createObjectURL(blob)
      a.download = 'orders.csv'
      a.click()
      URL.revokeObjectURL(a.href)
    })
    .catch(e => ElMessage.error(e?.msg || e?.message || '操作失败'))
}
function openRemark(row) {
  remarkRow.value = row
  remarkText.value = ''
  remarkDlg.value = true
}
async function submitRemark() {
  if (!remarkText.value.trim()) { ElMessage.warning('备注必填'); return }
  try {
    await post(`/mk/api/admin/orders/${remarkRow.value.order_no}/remark`, { remark: remarkText.value.trim() })
    ElMessage.success('已标记')
    remarkDlg.value = false
  } catch (e) { showErr(e) }
}
onMounted(load)
</script>

<template>
  <div class="page-card">
    <div class="filter-bar">
      <el-input v-model="query.orderNo" placeholder="订单号" clearable style="width:220px" @keyup.enter="onSearch" />
      <el-select v-model="query.status" placeholder="交易状态" clearable style="width:130px">
        <el-option v-for="(label, val) in TRADE_STATUS" :key="val" :value="Number(val)" :label="label" />
      </el-select>
      <el-date-picker v-model="dateRange" type="daterange" value-format="YYYY-MM-DD"
                      start-placeholder="开始日期" end-placeholder="结束日期" style="width:240px" />
      <el-button type="primary" @click="onSearch">查询</el-button>
      <el-button @click="exportCsv">导出 CSV</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="order_no" label="订单号" width="190" />
      <el-table-column prop="product_title" label="商品" min-width="180" show-overflow-tooltip />
      <el-table-column prop="school_name" label="学校" width="120" />
      <el-table-column prop="buyer_nickname" label="买家" width="100" />
      <el-table-column prop="seller_nickname" label="卖家" width="100" />
      <el-table-column label="金额" width="170">
        <template #default="{ row }">
          <div class="num">实付 ¥{{ row.total_amount }}</div>
          <div class="num" style="color:#909399;font-size:12px">费 ¥{{ row.platform_fee }} · 结 ¥{{ row.settle_amount }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="95">
        <template #default="{ row }">
          <el-tag :type="STATUS_TYPE[row.trade_status]" size="small">{{ TRADE_STATUS[row.trade_status] }}</el-tag>
          <div style="color:#909399;font-size:12px">支付 {{ row.pay_status }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="create_time" label="下单时间" width="160" />
      <el-table-column label="操作" width="100" fixed="right">
        <template #default="{ row }">
          <el-button link type="warning" @click="openRemark(row)">标记异常</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination background layout="total, prev, pager, next" :total="total"
                     :current-page="query.page" :page-size="query.pageSize"
                     @current-change="p => { query.page = p; load() }" />
    </div>

    <el-dialog v-model="remarkDlg" width="420px" :title="'标记异常：' + remarkRow?.order_no">
      <el-input v-model="remarkText" type="textarea" :rows="3" placeholder="内部备注，不影响订单状态机" />
      <template #footer>
        <el-button @click="remarkDlg = false">取消</el-button>
        <el-button type="primary" @click="submitRemark">确认</el-button>
      </template>
    </el-dialog>
  </div>
</template>
