<script setup>
// AD22~AD25 退款仲裁：列表 + 详情 + 仲裁（BUYER/SELLER）+ 失败重试
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { get, post, qs } from '../api'
import { showErr } from '../err'

const STATUS = { 0: '待卖家处理', 1: '待仲裁', 2: '退款中', 3: '已退款', 4: '已驳回', 5: '已撤回' }
const STATUS_TYPE = { 0: 'warning', 1: 'danger', 2: 'primary', 3: 'success', 4: 'info', 5: 'info' }
// 与 ct_refund.reason_type 注释对齐：1卖家未交付 2与描述不符 3商品损坏 4其他
const REASON = { 1: '卖家未交付', 2: '与描述不符', 3: '商品损坏', 4: '其他' }

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = ref({ page: 1, pageSize: 20, status: undefined })
const detail = ref(null)
const detailVisible = ref(false)
const arbDlg = ref(false)
const arbRow = ref(null)
const arbResult = ref('BUYER')
const arbRemark = ref('')

async function load() {
  loading.value = true
  try {
    const data = await get('/mk/api/admin/refunds' + qs(query.value))
    rows.value = data.list
    total.value = data.total
  } catch (e) { showErr(e) } finally { loading.value = false }
}
async function openDetail(row) {
  try {
    detail.value = await get('/mk/api/admin/refunds/' + row.refund_no)
    detailVisible.value = true
  } catch (e) { showErr(e) }
}
function openArbitrate(row) {
  arbRow.value = row
  arbResult.value = 'BUYER'
  arbRemark.value = ''
  arbDlg.value = true
}
async function submitArbitrate() {
  if (!arbRemark.value.trim()) { ElMessage.warning('仲裁说明必填'); return }
  try {
    await post(`/mk/api/admin/refunds/${arbRow.value.refund_no}/arbitrate`, {
      result: arbResult.value, remark: arbRemark.value.trim()
    })
    ElMessage.success('仲裁已提交')
    arbDlg.value = false
    detailVisible.value = false
    load()
  } catch (e) { showErr(e) }
}
async function retry(row) {
  await ElMessageBox.confirm('退款失败转仲裁人工核查？', '提示', { type: 'warning' })
  try {
    await post(`/mk/api/admin/refunds/${row.refund_no}/retry`)
    ElMessage.success('已转仲裁')
    load()
  } catch (e) { showErr(e) }
}
onMounted(load)
</script>

<template>
  <div class="page-card">
    <div class="filter-bar">
      <el-select v-model="query.status" placeholder="状态" clearable style="width:140px">
        <el-option v-for="(label, val) in STATUS" :key="val" :value="Number(val)" :label="label" />
      </el-select>
      <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="refund_no" label="退款单号" width="200" />
      <el-table-column prop="order_no" label="订单号" width="190" />
      <el-table-column prop="product_title" label="商品" min-width="160" show-overflow-tooltip />
      <el-table-column label="金额" width="90" class="num">
        <template #default="{ row }"><span class="money">¥{{ row.amount }}</span></template>
      </el-table-column>
      <el-table-column label="原因" width="110">
        <template #default="{ row }">{{ REASON[row.reason_type] || row.reason_type }}</template>
      </el-table-column>
      <el-table-column label="状态" width="95">
        <template #default="{ row }">
          <el-tag :type="STATUS_TYPE[row.status]" size="small">{{ STATUS[row.status] }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="create_time" label="申请时间" width="160" />
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button v-if="row.status === 1" link type="warning" @click="openArbitrate(row)">仲裁</el-button>
          <el-button v-if="row.status === 2" link type="danger" @click="retry(row)">失败转仲裁</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination background layout="total, prev, pager, next" :total="total"
                     :current-page="query.page" :page-size="query.pageSize"
                     @current-change="p => { query.page = p; load() }" />
    </div>

    <el-drawer v-model="detailVisible" title="退款详情" size="400px">
      <el-descriptions v-if="detail" :column="1" border size="small">
        <el-descriptions-item label="退款单号">{{ detail.refund_no }}</el-descriptions-item>
        <el-descriptions-item label="订单号">{{ detail.order_no }}</el-descriptions-item>
        <el-descriptions-item label="商品">{{ detail.product_title }}</el-descriptions-item>
        <el-descriptions-item label="金额"><span class="money">¥{{ detail.amount }}</span>（全额退款）</el-descriptions-item>
        <el-descriptions-item label="原因类型">{{ REASON[detail.reason_type] || detail.reason_type }}</el-descriptions-item>
        <el-descriptions-item label="买家说明">{{ detail.reason }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ STATUS[detail.status] }}</el-descriptions-item>
        <el-descriptions-item v-if="detail.arbitrate_remark" label="仲裁说明">{{ detail.arbitrate_remark }}（{{ detail.arbitrate_time }}）</el-descriptions-item>
        <el-descriptions-item v-if="detail.refund_time" label="到账时间">{{ detail.refund_time }}</el-descriptions-item>
        <el-descriptions-item label="申请时间">{{ detail.create_time }}</el-descriptions-item>
      </el-descriptions>
      <div v-if="detail && detail.status === 1" style="margin-top:14px">
        <el-button type="primary" @click="openArbitrate(detail)">发起仲裁</el-button>
      </div>
    </el-drawer>

    <el-dialog v-model="arbDlg" width="440px" title="退款仲裁">
      <el-form label-width="90px">
        <el-form-item label="仲裁结果">
          <el-radio-group v-model="arbResult">
            <el-radio value="BUYER">支持买家（退款）</el-radio>
            <el-radio value="SELLER">支持卖家（驳回）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="仲裁说明" required>
          <el-input v-model="arbRemark" type="textarea" :rows="3" placeholder="必填，写入仲裁留痕" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="arbDlg = false">取消</el-button>
        <el-button type="primary" @click="submitArbitrate">确认仲裁</el-button>
      </template>
    </el-dialog>
  </div>
</template>
