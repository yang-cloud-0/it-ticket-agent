package com.example.ticket.mq;

/** 消息体只带 id 和必要字段，消费者需要最新数据时自己查库，避免消息里的数据过期。 */
public record TicketCreatedMessage(Long ticketId, Long creatorId, String priority) {
}
