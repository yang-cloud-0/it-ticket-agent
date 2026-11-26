// 与后端字段一一对应；后端改字段名时这里会编译报错，比运行时才发现好定位
export type Role = 'EMPLOYEE' | 'AGENT' | 'ADMIN'
export type TicketStatus = 'NEW' | 'ASSIGNED' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED' | 'REOPENED' | 'CANCELLED'

export interface LoginUser {
  id: number
  username: string
  role: Role
  skillGroup: string | null
}

export interface Ticket {
  id: number
  title: string
  content: string
  category: string | null
  priority: string
  status: TicketStatus
  creatorId: number
  assigneeId: number | null
  createdAt: string
  resolvedAt: string | null
  slaDeadline: string | null
  escalateCount: number
  aiStatus: 'PENDING' | 'DONE'
  aiSource: 'LLM' | 'RULE' | null
  aiCategory: string | null
  aiPriority: string | null
  aiAssigneeId: number | null
  aiConfidence: number | null
  aiReason: string | null
}

export interface PageResult<T> {
  total: number
  page: number
  size: number
  records: T[]
}

export interface Agent {
  id: number
  realName: string
  skillGroup: string
}

export interface OpLog {
  id: number
  username: string | null
  action: string
  success: boolean
  message: string | null
  costMs: number
  createdAt: string
}
