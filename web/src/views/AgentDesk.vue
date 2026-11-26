<template>
  <el-row :gutter="16" style="margin-bottom: 16px">
    <el-col :span="8"><el-card><el-statistic title="本月已解决" :value="stats.resolved" /></el-card></el-col>
    <el-col :span="8"><el-card><el-statistic title="平均解决时长（分钟）" :value="stats.avgResolveMinutes ?? 0" /></el-card></el-col>
    <el-col :span="8"><el-card><el-statistic title="实时连接" :value="connected ? 1 : 0"><template #suffix>{{ connected ? '已连接' : '未连接' }}</template></el-statistic></el-card></el-col>
  </el-row>
  <el-card>
    <template #header>
      <div class="bar">
        <span>坐席工作台</span>
        <el-radio-group v-model="status" @change="reload">
          <el-radio-button value="">全部</el-radio-button>
          <el-radio-button value="NEW">待受理</el-radio-button>
          <el-radio-button value="ASSIGNED">已分派</el-radio-button>
          <el-radio-button value="IN_PROGRESS">处理中</el-radio-button>
        </el-radio-group>
      </div>
    </template>
    <el-table :data="page.records" v-loading="loading" @row-click="(t: Ticket) => (current = t)" :row-class-name="rowClass">
      <el-table-column prop="id" label="#" width="70" />
      <el-table-column prop="title" label="标题" min-width="180" />
      <el-table-column label="优先级" width="90">
        <template #default="{ row }">{{ row.priority }}<el-tag v-if="row.escalateCount" type="danger" size="small">升</el-tag></template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }"><el-tag :type="STATUS_TYPE[row.status]">{{ STATUS_LABEL[row.status] }}</el-tag></template>
      </el-table-column>
      <el-table-column label="AI 建议" min-width="260">
        <template #default="{ row }">
          <span v-if="row.aiStatus === 'PENDING'" class="muted">分析中…</span>
          <template v-else>
            <el-tag size="small" :type="row.aiSource === 'LLM' ? 'primary' : 'info'">{{ row.aiSource === 'LLM' ? '模型' : '规则' }}</el-tag>
            {{ CATEGORY_LABEL[row.aiCategory] }} · {{ row.aiPriority }}
            <span v-if="row.aiConfidence != null">· 置信度 {{ row.aiConfidence }}</span>
            <div class="muted">推荐：{{ agentName(row.aiAssigneeId) }}｜{{ row.aiReason }}</div>
          </template>
        </template>
      </el-table-column>
      <el-table-column label="处理人" width="120"><template #default="{ row }">{{ agentName(row.assigneeId) }}</template></el-table-column>
      <el-table-column label="SLA 截止" width="140"><template #default="{ row }">{{ fmt(row.slaDeadline) }}</template></el-table-column>
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status === 'NEW'">
            <el-button v-if="auth.user?.role === 'AGENT'" link type="primary" @click.stop="claim(row)">抢单</el-button>
            <el-button v-if="auth.user?.role === 'ADMIN' && row.aiAssigneeId" link type="primary" @click.stop="adopt(row)">采纳推荐</el-button>
          </template>
          <template v-if="row.assigneeId === auth.user?.id">
            <el-button v-if="['ASSIGNED', 'REOPENED'].includes(row.status)" link type="warning" @click.stop="act(row, 'IN_PROGRESS')">开始处理</el-button>
            <el-button v-if="row.status === 'IN_PROGRESS'" link type="success" @click.stop="act(row, 'RESOLVED')">已解决</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination layout="prev, pager, next, total" :total="page.total" :page-size="size" v-model:current-page="pageNo" @current-change="load" />
  </el-card>
  <TicketDrawer :ticket="current" @close="current = null" />
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElNotification } from 'element-plus'
import { api } from '../api'
import type { Agent, PageResult, Ticket, TicketStatus } from '../api/types'
import { CATEGORY_LABEL, STATUS_LABEL, STATUS_TYPE, fmt } from '../labels'
import { useAuth } from '../stores/auth'
import { subscribeLive } from '../stores/live'
import TicketDrawer from '../components/TicketDrawer.vue'

const auth = useAuth()
const size = 10
const pageNo = ref(1)
const status = ref<TicketStatus | ''>('')
const page = ref<PageResult<Ticket>>({ total: 0, page: 1, size, records: [] })
const loading = ref(false)
const current = ref<Ticket | null>(null)
const agents = ref<Agent[]>([])
const stats = ref({ resolved: 0, avgResolveMinutes: null as number | null })
const connected = ref(false)
const flash = ref(new Set<number>())

const agentName = (id: number | null) => (id ? agents.value.find((a) => a.id === id)?.realName ?? `#${id}` : '-')
const rowClass = ({ row }: { row: Ticket }) => (flash.value.has(row.id) ? 'flash' : '')

async function load() {
  loading.value = true
  try {
    page.value = await api.tickets({ page: pageNo.value, size, status: status.value })
  } finally {
    loading.value = false
  }
}
const reload = () => ((pageNo.value = 1), load())

async function loadStats() {
  const now = new Date()
  const from = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-01`
  const to = now.toISOString().slice(0, 10)
  stats.value = await api.stats(from, to)
}

async function claim(t: Ticket) {
  await api.claim(t.id) // 被别人抢走时后端返回 409，拦截器会弹出提示
  ElMessage.success('抢单成功')
  load()
}
async function adopt(t: Ticket) {
  await api.assign(t.id, t.aiAssigneeId!)
  ElMessage.success(`已指派给 ${agentName(t.aiAssigneeId)}`)
  load()
}
async function act(t: Ticket, target: TicketStatus) {
  await api.changeStatus(t.id, target)
  load()
  loadStats()
}

/** SSE 推送：只替换变化的那一行，不整表刷新，避免坐席正在看的列表跳动。 */
async function onLive(event: string, data: any) {
  const id: number = data.ticketId ?? data.id
  const idx = page.value.records.findIndex((r) => r.id === id)
  if (idx >= 0) {
    page.value.records[idx] = await api.ticket(id)
  } else if (event === 'ticket.classified' && pageNo.value === 1) {
    await load()
    ElNotification({ title: '新工单', message: `#${id} 已完成自动分类`, type: 'info', duration: 3000 })
  }
  flash.value.add(id)
  setTimeout(() => flash.value.delete(id), 1500)
}

let stop = () => {}
onMounted(async () => {
  agents.value = await api.agents()
  load()
  loadStats()
  stop = subscribeLive(onLive)
  connected.value = true
})
onUnmounted(() => stop())
</script>

<style scoped>
.bar { display: flex; justify-content: space-between; align-items: center; }
.muted { color: #909399; font-size: 12px; }
:deep(.flash) { background: #fdf6ec !important; transition: background 1s; }
</style>
