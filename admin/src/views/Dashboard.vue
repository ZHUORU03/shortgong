<script setup>
// AD34 总览 + AD35 趋势（ECharts 折线）
import { ref, onMounted } from 'vue'
import * as echarts from 'echarts'
import { get } from '../api'

const ov = ref(null)
const trendRange = ref(7)
const trendMetric = ref('order')
let chart = null

async function loadOverview() {
  ov.value = await get('/mk/api/admin/dashboard/overview')
}
async function loadTrend() {
  const data = await get(`/mk/api/admin/dashboard/trend?metric=${trendMetric.value}&range=${trendRange.value}`)
  const list = data.list || []
  const dates = list.map(x => x.date)
  const counts = list.map(x => Number(x.count))
  const series = [{ name: '订单数', type: 'line', smooth: true, data: counts, areaStyle: { opacity: 0.12 } }]
  if (trendMetric.value === 'order') {
    series.push({ name: 'GMV(元)', type: 'line', smooth: true, data: list.map(x => Number(x.gmv || 0)), yAxisIndex: 1 })
  }
  const option = {
    tooltip: { trigger: 'axis' },
    legend: { data: series.map(s => s.name) },
    grid: { left: 48, right: 48, top: 36, bottom: 28 },
    xAxis: { type: 'category', data: dates },
    yAxis: [
      { type: 'value', name: '单数' },
      { type: 'value', name: '元', yAxisIndex: 1, splitLine: { show: false } }
    ],
    series
  }
  if (!chart) chart = echarts.init(document.getElementById('trend-chart'))
  chart.setOption(option, true)
}
function onMetricChange() {
  loadTrend().catch(() => {})
}

onMounted(async () => {
  await loadOverview().catch(() => {})
  await loadTrend().catch(() => {})
  window.addEventListener('resize', () => chart && chart.resize())
})
</script>

<template>
  <div>
    <template v-if="ov">
      <div class="stat-grid">
        <div class="stat-card">
          <div class="label">今日 GMV</div>
          <div class="value red num">¥{{ ov.today?.gmv }}</div>
          <div class="label">服务费 ¥{{ ov.today?.platformFee }} · {{ ov.today?.orderCount }} 单 · 新用户 {{ ov.today?.newUsers }}</div>
        </div>
        <div class="stat-card">
          <div class="label">近 7 日 GMV</div>
          <div class="value num">¥{{ ov.d7?.gmv }}</div>
          <div class="label">服务费 ¥{{ ov.d7?.platformFee }} · {{ ov.d7?.orderCount }} 单 · 新用户 {{ ov.d7?.newUsers }}</div>
        </div>
        <div class="stat-card">
          <div class="label">近 30 日 GMV</div>
          <div class="value num">¥{{ ov.d30?.gmv }}</div>
          <div class="label">服务费 ¥{{ ov.d30?.platformFee }} · {{ ov.d30?.orderCount }} 单 · 新用户 {{ ov.d30?.newUsers }}</div>
        </div>
        <div class="stat-card">
          <div class="label">在售商品</div>
          <div class="value">{{ ov.onSaleProducts }}</div>
          <div class="label">待办：退款 {{ ov.todo?.pendingRefunds }} · 结算失败 {{ ov.todo?.failedSettlements }}</div>
        </div>
      </div>
      <div class="page-card">
        <div class="filter-bar" style="margin-bottom:4px">
          <el-radio-group v-model="trendMetric" size="small" @change="onMetricChange">
            <el-radio-button value="order">订单 / GMV</el-radio-button>
            <el-radio-button value="user">新增用户</el-radio-button>
          </el-radio-group>
          <el-select v-model="trendRange" size="small" style="width:110px" @change="onMetricChange">
            <el-option :value="7" label="近 7 天" />
            <el-option :value="30" label="近 30 天" />
            <el-option :value="90" label="近 90 天" />
          </el-select>
        </div>
        <div id="trend-chart" style="height:300px"></div>
      </div>
    </template>
  </div>
</template>
