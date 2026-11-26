package com.example.ticket.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 消费端的两件事：幂等 + 失败重试。
 *
 * <p>幂等：MQ 只保证"至少一次"，网络抖动、消费者重启都会导致重复投递。
 * 用 messageId 在 Redis 里 SET NX 一个"处理中"标记，处理成功改成"已完成"并保留 1 天；
 * 处理失败删除标记，让重试消息能再次进入。
 *
 * <p>重试：不用 Spring 的本地重试（会阻塞消费线程），而是把消息转发到 xxx.retry 队列，
 * TTL 到期后经死信路由回原队列；重试次数记在消息头里，用完了进停车场队列。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReliableConsumer {
    private final StringRedisTemplate redis;
    private final RabbitTemplate rabbitTemplate;
    @Value("${app.mq.max-retries}")
    private int maxRetries;

    @FunctionalInterface
    public interface Handler {
        void handle() throws Exception;
    }

    public void consume(String queue, Message message, Handler handler) {
        MessageProperties props = message.getMessageProperties();
        String key = "mq:consumed:" + queue + ":" + props.getMessageId();
        Boolean first = redis.opsForValue().setIfAbsent(key, "PROCESSING", Duration.ofMinutes(5));
        if (!Boolean.TRUE.equals(first)) {
            log.info("重复消息，跳过 queue={} id={} 状态={}", queue, props.getMessageId(), redis.opsForValue().get(key));
            return;
        }
        try {
            handler.handle();
            redis.opsForValue().set(key, "DONE", Duration.ofDays(1));
        } catch (Exception e) {
            redis.delete(key);
            Integer retried = props.getHeader(MqNames.HEADER_RETRY);
            int n = retried == null ? 0 : retried;
            if (n < maxRetries) {
                props.setHeader(MqNames.HEADER_RETRY, n + 1);
                rabbitTemplate.send("", MqNames.retryQueue(queue), message);
                log.warn("消费失败，第 {} 次重试 queue={} id={}: {}", n + 1, queue, props.getMessageId(), e.getMessage());
            } else {
                rabbitTemplate.send("", MqNames.Q_PARKING, message);
                log.error("重试 {} 次仍失败，进入停车场 queue={} id={}", n, queue, props.getMessageId(), e);
            }
        }
    }
}
