export const STATUS_LABEL: Record<string, string> = {
  NEW: '待受理', ASSIGNED: '已分派', IN_PROGRESS: '处理中', RESOLVED: '已解决',
  CLOSED: '已关闭', REOPENED: '已重开', CANCELLED: '已撤销',
}
export const STATUS_TYPE: Record<string, '' | 'success' | 'warning' | 'info' | 'danger'> = {
  NEW: 'danger', ASSIGNED: 'warning', IN_PROGRESS: 'warning', RESOLVED: 'success',
  CLOSED: 'info', REOPENED: 'danger', CANCELLED: 'info',
}
export const CATEGORY_LABEL: Record<string, string> = {
  NETWORK: '网络', ACCOUNT: '账号权限', HARDWARE: '硬件', SOFTWARE: '软件', OTHER: '其他',
}
export const fmt = (s: string | null) => (s ? s.replace('T', ' ').slice(0, 16) : '-')
