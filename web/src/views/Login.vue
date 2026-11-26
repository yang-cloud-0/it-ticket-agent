<template>
  <el-card class="login">
    <h2>IT 服务工单平台</h2>
    <el-form @submit.prevent="submit">
      <el-form-item><el-input v-model="username" placeholder="用户名" /></el-form-item>
      <el-form-item><el-input v-model="password" type="password" placeholder="密码" show-password /></el-form-item>
      <el-button type="primary" native-type="submit" :loading="loading" style="width: 100%">登录</el-button>
    </el-form>
    <p class="tip">演示账号（密码均为 123456）：员工 emp1 / emp2，坐席 agent_net / agent_acc / agent_hw / agent_sw，管理员 admin</p>
  </el-card>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuth } from '../stores/auth'

const username = ref('emp1')
const password = ref('123456')
const loading = ref(false)
const auth = useAuth()
const router = useRouter()

async function submit() {
  loading.value = true
  try {
    await auth.login(username.value, password.value)
    router.push(auth.isStaff ? '/desk' : '/my')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login { width: 380px; margin: 12vh auto; }
.tip { color: #909399; font-size: 12px; line-height: 1.6; }
</style>
