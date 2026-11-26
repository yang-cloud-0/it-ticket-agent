import { TOKEN_KEY } from '../api/http'

type Handler = (event: string, data: any) => void

/**
 * SSE 订阅。EventSource 断线后浏览器会自动重连（包括后端发版、主动关闭连接时），
 * 所以这里只负责建立连接和分发事件。EventSource 不能设置请求头，token 只能放在 URL 上。
 */
export function subscribeLive(onEvent: Handler): () => void {
  const token = localStorage.getItem(TOKEN_KEY)
  if (!token) return () => {}
  const es = new EventSource(`/api/sse/subscribe?token=${encodeURIComponent(token)}`)
  for (const name of ['ticket.classified', 'ticket.updated']) {
    es.addEventListener(name, (e) => onEvent(name, JSON.parse((e as MessageEvent).data)))
  }
  return () => es.close()
}
