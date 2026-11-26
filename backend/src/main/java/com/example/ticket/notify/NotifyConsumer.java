package com.example.ticket.notify;

import com.example.ticket.mq.MqNames;
import com.example.ticket.mq.ReliableConsumer;
import com.example.ticket.mq.TicketCreatedMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** 工单受理通知：写一条站内信给提单人。 */
@Component
@RequiredArgsConstructor
public class NotifyConsumer {
    private final ReliableConsumer reliable;
    private final NotificationMapper mapper;
    private final ObjectMapper json;

    @RabbitListener(queues = MqNames.Q_NOTIFY, containerFactory = "rawListenerFactory")
    public void onMessage(Message message) {
        reliable.consume(MqNames.Q_NOTIFY, message, () -> {
            TicketCreatedMessage m = json.readValue(message.getBody(), TicketCreatedMessage.class);
            Notification n = new Notification();
            n.setUserId(m.creatorId());
            n.setTicketId(m.ticketId());
            n.setContent("你的工单 #" + m.ticketId() + " 已受理，正在为你匹配处理人");
            mapper.insert(n);
        });
    }
}
