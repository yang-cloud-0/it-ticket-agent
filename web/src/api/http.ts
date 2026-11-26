import axios from 'axios'
import { ElMessage } from 'element-plus'

export const TOKEN_KEY = 'ticket-token'

const http = axios.create({ baseURL: '/api', timeout: 15000 })

http.interceptors.request.use((cfg) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) cfg.headers.Authorization = `Bearer ${token}`
  return cfg
})

// 后端统一返回 { code, message, data }：这里拆掉外壳，业务代码直接拿 data；非 0 统一弹提示
http.interceptors.response.use(
  (resp) => resp.data.data,
  (err) => {
    const status = err.response?.status
    const msg = err.response?.data?.message ?? '网络异常，请稍后重试'
    if (status === 401) {
      localStorage.removeItem(TOKEN_KEY)
      if (location.pathname !== '/login') location.href = '/login'
    } else {
      ElMessage.error(msg)
    }
    return Promise.reject(err)
  },
)

export default http
