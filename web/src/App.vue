<template>
  <el-container style="min-height: 100vh">
    <el-header v-if="auth.user" class="header">
      <strong>IT 服务工单平台</strong>
      <span class="who">
        {{ auth.user.username }}（{{ roleLabel[auth.user.role] }}{{ auth.user.skillGroup ? ' · ' + auth.user.skillGroup : '' }}）
        <el-button link type="primary" @click="logout">退出</el-button>
      </span>
    </el-header>
    <el-main><router-view /></el-main>
  </el-container>
</template>

<script setup lang="ts">
import { useRouter } from 'vue-router'
import { useAuth } from './stores/auth'

const auth = useAuth()
const router = useRouter()
const roleLabel = { EMPLOYEE: '员工', AGENT: '坐席', ADMIN: '管理员' } as const
function logout() {
  auth.logout()
  router.push('/login')
}
</script>

<style>
body { margin: 0; font-family: -apple-system, 'PingFang SC', 'Microsoft YaHei', sans-serif; background: #f5f7fa; }
.header { display: flex; justify-content: space-between; align-items: center; background: #fff; border-bottom: 1px solid #e4e7ed; }
.who { color: #606266; font-size: 14px; }
</style>
