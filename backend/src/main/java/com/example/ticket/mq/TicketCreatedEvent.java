package com.example.ticket.mq;

/** Spring 进程内事件：在事务里发布，事务提交后才真正转发到 MQ。 */
public record TicketCreatedEvent(Long ticketId, Long creatorId, String priority, java.time.LocalDateTime slaDeadline) {
}
