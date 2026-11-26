package com.example.ticket.ai;

/** 分类完成事件：后续提交里由 SSE 推送给坐席台。 */
public record TicketClassifiedEvent(Long ticketId, ClassificationResult result) {
}
