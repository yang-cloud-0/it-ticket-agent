package com.example.ticket.sla;

import java.time.LocalDateTime;

/** deadline 用来识别过期的计时消息：工单优先级被人工调整后，旧的计时消息到期时直接忽略。 */
public record SlaMessage(Long ticketId, String priority, LocalDateTime deadline) {
}
