package com.example.ticket.sla;

import org.springframework.amqp.core.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * SLA 延时：TTL + 死信队列。
 * <pre>
 * 发送到 ticket.sla.delay.P3（队列 TTL = 8 小时，没有消费者）
 *   ──到期成为死信──▶ ticket.sla（DLX）──▶ ticket.sla.expired ──▶ SlaConsumer 检查并升级
 * </pre>
 * 为什么每个优先级一个延时队列，而不是一个队列 + 每条消息单独设置过期时间：
 * RabbitMQ 只检查队头消息是否过期，一条 24 小时的消息排在前面，后面 30 分钟的消息即使到期了也出不来。
 * 同一个队列里 TTL 一样，就不存在这个问题。
 * 代价：队列 TTL 声明后不能直接修改（重新声明会 PRECONDITION_FAILED），改时限需要删队列重建。
 */
@Configuration
@EnableConfigurationProperties(SlaProperties.class)
public class SlaMqConfig {
    public static final String DLX = "ticket.sla";
    public static final String Q_EXPIRED = "ticket.sla.expired";
    public static final String[] PRIORITIES = {"P1", "P2", "P3", "P4"};

    public static String delayQueue(String priority) {
        return "ticket.sla.delay." + priority;
    }

    @Bean
    public Declarables slaQueues(SlaProperties sla) {
        DirectExchange dlx = ExchangeBuilder.directExchange(DLX).durable(true).build();
        Queue expired = QueueBuilder.durable(Q_EXPIRED).build();
        Declarables d = new Declarables(dlx, expired, BindingBuilder.bind(expired).to(dlx).with("expired"));
        for (String p : PRIORITIES) {
            d.getDeclarables().add(QueueBuilder.durable(delayQueue(p))
                    .ttl((int) sla.of(p).toMillis())
                    .deadLetterExchange(DLX)
                    .deadLetterRoutingKey("expired")
                    .build());
        }
        return d;
    }
}
