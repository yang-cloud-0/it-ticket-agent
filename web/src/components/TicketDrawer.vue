<template>
  <el-drawer :model-value="!!ticket" size="520px" :title="ticket ? `#${ticket.id} ${ticket.title}` : ''" @close="$emit('close')">
    <template v-if="ticket">
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="状态"><el-tag :type="STATUS_TYPE[ticket.status]">{{ STATUS_LABEL[ticket.status] }}</el-tag></el-descriptions-item>
        <el-descriptions-item label="优先级">{{ ticket.priority }}<el-tag v-if="ticket.escalateCount" type="danger" size="small" style="margin-left: 6px">已升级 {{ ticket.escalateCount }} 次</el-tag></el-descriptions-item>
        <el-descriptions-item label="分类">{{ CATEGORY_LABEL[ticket.category ?? ''] ?? '待分类' }}</el-descriptions-item>
        <el-descriptions-item label="SLA 截止">{{ fmt(ticket.slaDeadline) }}</el-descriptions-item>
        <el-descriptions-item label="描述" :span="2">{{ ticket.content }}</el-descriptions-item>
      </el-descriptions>
      <h4>操作日志</h4>
      <el-timeline>
        <el-timeline-item v-for="l in logs" :key="l.id" :timestamp="fmt(l.createdAt)" :type="l.success ? 'success' : 'danger'">
          {{ l.username ?? '系统' }} · {{ l.action }}<span v-if="!l.success || l.message" class="msg"> · {{ l.message }}</span>
        </el-timeline-item>
      </el-timeline>
    </template>
  </el-drawer>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { api } from '../api'
import type { OpLog, Ticket } from '../api/types'
import { CATEGORY_LABEL, STATUS_LABEL, STATUS_TYPE, fmt } from '../labels'

const props = defineProps<{ ticket: Ticket | null }>()
defineEmits<{ close: [] }>()
const logs = ref<OpLog[]>([])
watch(
  () => props.ticket?.id,
  async (id) => {
    logs.value = id ? await api.logs(id) : []
  },
)
</script>

<style scoped>
.msg { color: #909399; }
</style>
