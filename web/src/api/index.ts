import http from './http'
import type { Agent, LoginUser, OpLog, PageResult, Ticket, TicketStatus } from './types'

export const api = {
  login: (username: string, password: string) =>
    http.post<unknown, { token: string; user: LoginUser }>('/auth/login', { username, password }),
  me: () => http.get<unknown, LoginUser>('/auth/me'),
  agents: () => http.get<unknown, Agent[]>('/users/agents'),

  tickets: (params: { page: number; size: number; status?: TicketStatus | '' }) =>
    http.get<unknown, PageResult<Ticket>>('/tickets', { params: { ...params, status: params.status || undefined } }),
  ticket: (id: number) => http.get<unknown, Ticket>(`/tickets/${id}`),
  logs: (id: number) => http.get<unknown, OpLog[]>(`/tickets/${id}/logs`),
  create: (body: { requestId: string; title: string; content: string; category?: string; priority?: string }) =>
    http.post<unknown, Ticket>('/tickets', body),
  changeStatus: (id: number, target: TicketStatus) => http.patch<unknown, Ticket>(`/tickets/${id}/status`, { target }),
  claim: (id: number) => http.post<unknown, Ticket>(`/tickets/${id}/claim`),
  assign: (id: number, assigneeId: number) => http.post<unknown, Ticket>(`/tickets/${id}/assign`, { assigneeId }),
  stats: (from: string, to: string) =>
    http.get<unknown, { resolved: number; avgResolveMinutes: number | null; createdByCategory: { category: string; cnt: number }[] }>(
      '/tickets/stats',
      { params: { from, to } },
    ),
}
