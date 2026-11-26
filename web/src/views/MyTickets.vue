<template>
  <el-card>
    <template #header>
      <div class="bar">
        <span>我的工单</span>
        <el-button type="primary" @click="openCreate">提交工单</el-button>
      </div>
    </template>
    <el-table :data="page.records" v-loading="loading" @row-click="(t: Ticket) => (current = t)">
      <el-table-column prop="id" label="#" width="70" />
      <el-table-column prop="title" label="标题" />
      <el-table-column label="分类" width="110">
        <template #default="{ row }">{{ row.category ? CATEGORY_LABEL[row.category] : '分类中…' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }"><el-tag :type="STATUS_TYPE[row.status]">{{ STATUS_LABEL[row.status] }}</el-tag></template>
      </el-table-column>
      <el-table-column label="提交时间" width="150"><template #default="{ row }">{{ fmt(row.createdAt) }}</template></el-table-column>
      <el-table-column label="操作" width="160">
        <template #default="{ row }">
          <el-button v-if="['NEW', 'ASSIGNED'].includes(row.status)" link type="danger" @click.stop="act(row, 'CANCELLED')">撤销</el-button>
          <template v-if="row.status === 'RESOLVED'">
            <el-button link type="success" @click.stop="act(row, 'CLOSED')">确认关闭</el-button>
            <el-button link type="warning" @click.stop="act(row, 'REOPENED')">没解决</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination layout="prev, pager, next, total" :total="page.total" :page-size="size" v-model:current-page="pageNo" @current-change="load" />
  </el-card>

  <el-dialog v-model="createVisible" title="提交工单" width="520px">
    <el-form :model="form" label-width="70px">
      <el-form-item label="标题"><el-input v-model="form.title" maxlength="100" show-word-limit /></el-form-item>
      <el-form-item label="描述"><el-input v-model="form.content" type="textarea" :rows="4" maxlength="2000" /></el-form-item>
      <el-form-item label="分类">
        <el-select v-model="form.category" clearable placeholder="不确定可不选，系统自动分类">
          <el-option v-for="(v, k) in CATEGORY_LABEL" :key="k" :label="v" :value="k" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <!-- 防重第一层：提交中按钮置灰；requestId 在打开弹窗时生成，重复点击、网络重试都带同一个 -->
      <el-button type="primary" :loading="submitting" @click="submit">提交</el-button>
    </template>
  </el-dialog>

  <TicketDrawer :ticket="current" @close="current = null" />
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import type { PageResult, Ticket, TicketStatus } from '../api/types'
import { CATEGORY_LABEL, STATUS_LABEL, STATUS_TYPE, fmt } from '../labels'
import { subscribeLive } from '../stores/live'
import TicketDrawer from '../components/TicketDrawer.vue'

const size = 10
const pageNo = ref(1)
const page = ref<PageResult<Ticket>>({ total: 0, page: 1, size, records: [] })
const loading = ref(false)
const current = ref<Ticket | null>(null)
const createVisible = ref(false)
const submitting = ref(false)
const form = reactive({ requestId: '', title: '', content: '', category: '' })

async function load() {
  loading.value = true
  try {
    page.value = await api.tickets({ page: pageNo.value, size })
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(form, { requestId: crypto.randomUUID(), title: '', content: '', category: '' })
  createVisible.value = true
}

async function submit() {
  if (!form.title.trim() || !form.content.trim()) return ElMessage.warning('标题和描述都要填写')
  submitting.value = true
  try {
    await api.create({ ...form, category: form.category || undefined })
    createVisible.value = false
    ElMessage.success('已提交，系统正在自动分类')
    load()
  } finally {
    submitting.value = false
  }
}

async function act(t: Ticket, target: TicketStatus) {
  await api.changeStatus(t.id, target)
  load()
}

let stop = () => {}
onMounted(() => {
  load()
  stop = subscribeLive(() => load()) // 坐席抢单、处理状态变化时自动刷新
})
onUnmounted(() => stop())
</script>

<style scoped>
.bar { display: flex; justify-content: space-between; align-items: center; }
</style>
