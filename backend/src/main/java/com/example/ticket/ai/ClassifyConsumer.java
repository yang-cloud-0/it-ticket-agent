package com.example.ticket.ai;

import com.example.ticket.cache.TicketCacheService;
import com.example.ticket.mq.MqNames;
import com.example.ticket.mq.ReliableConsumer;
import com.example.ticket.mq.TicketCreatedMessage;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 异步分类：在 MQ 消费线程里调大模型，不占用提单请求的线程和数据库连接。
 * 调用期间不开事务，拿到结果后用一条带条件的 UPDATE 写回（WHERE ai_status = 'PENDING'），重复消息不会重复写。
 */
@Component
@RequiredArgsConstructor
public class ClassifyConsumer {
    private final ReliableConsumer reliable;
    private final TicketMapper ticketMapper;
    private final TicketClassifier classifier;
    private final TicketCacheService cache;
    private final ApplicationEventPublisher events;
    private final ObjectMapper json;

    @RabbitListener(queues = MqNames.Q_AI, containerFactory = "rawListenerFactory")
    public void onMessage(Message message) {
        reliable.consume(MqNames.Q_AI, message, () -> {
            TicketCreatedMessage m = json.readValue(message.getBody(), TicketCreatedMessage.class);
            Ticket t = ticketMapper.selectById(m.ticketId());
            if (t == null || !"PENDING".equals(t.getAiStatus())) {
                return;
            }
            ClassificationResult r = classifier.classify(t);
            if (ticketMapper.saveAiResult(t.getId(), r) > 0) {
                cache.evictAfterWrite(t.getId());
                events.publishEvent(new TicketClassifiedEvent(t.getId(), r));
            }
        });
    }
}
