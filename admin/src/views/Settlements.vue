<script setup>
// AD26~AD28 结算管理：列表（失败优先）+ 手动重试 + 对账视图
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { get, post, qs } from '../api'
import { showErr } from '../err'

// 与 TradeEnums.SettleStatus 对齐：0待转账 1转账中 2待卖家确认 3已到账 4失败重试 5转人工 6已过期
const STATUS = { 0: '待转账', 1: '转账中', 2: '待卖家确认', 3: '已到账', 4: '失败重试', 5: '转人工', 6: '已过期' }
const STATUS_TYPE = { 0: 'warning', 1: 'primary', 2: 'warning', 3: 'success', 4: 'danger', 5: 'danger', 6: 'info' }

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = ref({ page: 1, pageSize: 20, status: undefined })
const financeDate = ref('')
const finance = ref(null)

async function load() {
  loading.value = true
  try {
    const data = await get('/mk/api/admin/settlements' + qs(query.value))
    rows.value = data.list
    total.value = data.total
  } catch (e) { showErr(e) } finally { loading.value = false }
}
async function retry(row) {
  await ElMessageBox.confirm(`对账单 ${row.out_bill_no} 重试转账？`, '提示', { type: 'warning' })
  try {
    await post(`/mk/api/admin/settlements/${row.out_bill_no}/retry`)
    ElMessage.success('已重置为待转账')
    load()
  } catch (e) { showErr(e) }
}
async function loadFinance() {
  try {
    finance.value = await get('/mk/api/admin/finance/daily' + qs({ date: financeDate.value }))
  } catch (e) { showErr(e) }
}
onMounted(load)
</script>

<template>
  <div>
    <div class="page-card" style="margin-bottom:16px">
      <div class="filter-bar">
        <el-select v-model="query.status" placeholder="状态" clearable style="width:140px">
          <el-option v-for="(label, val) in STATUS" :key="val" :value="Number(val)" :label="label" />
        </el-select>
        <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
      </div>
      <el-table :data="rows" v-loading="loading" stripe>
        <el-table-column prop="out_bill_no" label="账单号" width="210" />
        <el-table-column prop="order_no" label="订单号" width="190" />
        <el-table-column prop="product_title" label="商品" min-width="150" show-overflow-tooltip />
        <el-table-column prop="seller_nickname" label="卖家" width="100" />
        <el-table-column label="金额" width="190">
          <template #default="{ row }">
            <div class="num">到账 <span class="money">¥{{ row.amount }}</span></div>
            <div class="num" style="color:#909399;font-size:12px">标 ¥{{ row.total_amount }} · 费 ¥{{ row.platform_fee }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="STATUS_TYPE[row.status]" size="small">{{ STATUS[row.status] }}</el-tag>
            <div v-if="row.retry_count > 0" style="color:#909399;font-size:12px">重试 {{ row.retry_count }} 次</div>
          </template>
        </el-table-column>
        <el-table-column prop="fail_reason" label="失败原因" min-width="140" show-overflow-tooltip />
        <el-table-column prop="create_time" label="创建时间" width="160" />
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button v-if="[4, 5].includes(row.status)" link type="primary" @click="retry(row)">重试转账</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination background layout="total, prev, pager, next" :total="total"
                       :current-page="query.page" :page-size="query.pageSize"
                       @current-change="p => { query.page = p; load() }" />
      </div>
    </div>

    <div class="page-card">
      <div class="filter-bar">
        <span style="font-weight:600">每日对账（AD28）</span>
        <el-date-picker v-model="financeDate" type="date" value-format="YYYY-MM-DD" placeholder="默认今天"
                        style="width:160px" @change="loadFinance" />
        <el-button @click="loadFinance">查询</el-button>
      </div>
      <el-descriptions v-if="finance" :column="3" border>
        <el-descriptions-item label="GMV"><span class="num">¥{{ finance.gmv }}</span></el-descriptions-item>
        <el-descriptions-item label="平台服务费"><span class="num money">¥{{ finance.fee }}</span></el-descriptions-item>
        <el-descriptions-item label="退款支出"><span class="num">¥{{ finance.refunded }}</span></el-descriptions-item>
      </el-descriptions>
    </div>
  </div>
</template>
