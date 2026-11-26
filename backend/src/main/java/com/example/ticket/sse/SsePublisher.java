package com.example.ticket.sse;

import com.example.ticket.ai.TicketClassifiedEvent;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketChangedEvent;
import com.example.ticket.ticket.TicketMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Map;

/** 业务事件 → Redis Pub/Sub → 各实例的 SseHub。 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class SsePublisher {
    static final String CHANNEL = "ticket:sse";
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final TicketMapper ticketMapper;

    public void broadcast(SseMessage m) {
        try {
            redis.convertAndSend(CHANNEL, json.writeValueAsString(m));
        } catch (Exception e) {
            log.warn("SSE 广播失败 event={}: {}", m.event(), e.getMessage()); // 推送失败不影响业务，前端刷新即可看到
        }
    }

    /** 分类结果：推给坐席台。 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onClassified(TicketClassifiedEvent e) {
        broadcast(new SseMessage("ticket.classified", e.ticketId(), true, List.of(), Map.of("ticketId", e.ticketId(), "ai", e.result())));
    }

    /** 状态变化：推给坐席台和提单人。 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onChanged(TicketChangedEvent e) {
        Ticket t = ticketMapper.selectById(e.ticketId());
        if (t != null) {
            broadcast(new SseMessage("ticket.updated", t.getId(), true, List.of(t.getCreatorId()), t));
        }
    }

    @Bean
    public RedisMessageListenerContainer sseListener(RedisConnectionFactory cf, SseHub hub) {
        RedisMessageListenerContainer c = new RedisMessageListenerContainer();
        c.setConnectionFactory(cf);
        c.addMessageListener((message, pattern) -> {
            try {
                hub.dispatch(json.readValue(message.getBody(), SseMessage.class));
            } catch (Exception ex) {
                log.warn("解析 SSE 广播失败: {}", ex.getMessage());
            }
        }, new ChannelTopic(CHANNEL));
        return c;
    }
}
