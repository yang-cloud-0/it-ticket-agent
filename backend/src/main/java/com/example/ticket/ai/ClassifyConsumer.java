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
import org.springframework.stereotype.Component;

/** 异步分类：这一版先用规则，后续提交换成大模型 + 规则兜底。 */
@Component
@RequiredArgsConstructor
public class ClassifyConsumer {
    private final ReliableConsumer reliable;
    private final TicketMapper ticketMapper;
    private final RuleClassifier rules;
    private final TicketCacheService cache;
    private final ObjectMapper json;

    @RabbitListener(queues = MqNames.Q_AI, containerFactory = "rawListenerFactory")
    public void onMessage(Message message) {
        reliable.consume(MqNames.Q_AI, message, () -> {
            TicketCreatedMessage m = json.readValue(message.getBody(), TicketCreatedMessage.class);
            Ticket t = ticketMapper.selectById(m.ticketId());
            if (t == null || t.getCategory() != null) {
                return; // 员工自己选了分类就不覆盖
            }
            var r = rules.classify(t.getTitle(), t.getContent());
            // 只更新分类字段，不用 updateById：整行更新会带上 version，
            // 和坐席抢单并发时要么让抢单误报"已被抢走"，要么自己更新失败丢掉分类结果
            if (ticketMapper.fillCategory(t.getId(), r.category()) > 0) {
                cache.evictAfterWrite(t.getId());
            }
        });
    }
}
