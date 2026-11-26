package com.example.ticket.sse;

import java.util.List;

/**
 * 跨实例广播的推送消息。toStaff=true 推给所有坐席和管理员；toUserIds 再额外推给指定用户（如提单人）。
 */
public record SseMessage(String event, Long ticketId, boolean toStaff, List<Long> toUserIds, Object data) {
}
