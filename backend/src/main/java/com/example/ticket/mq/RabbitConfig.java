package com.example.ticket.mq;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.amqp.support.converter.SimpleMessageConverter;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.example.ticket.mq.MqNames.*;

/**
 * 拓扑：
 * <pre>
 *                        ┌─▶ ticket.created.ai ─────▶ AI 分类消费者
 * ticket.topic ──created─┤
 *                        └─▶ ticket.created.notify ─▶ 通知消费者
 * 消费失败 ─▶ xxx.retry（TTL 到期）──死信──▶ 回到 xxx；超过最大次数 ─▶ ticket.parking
 * </pre>
 */
@Slf4j
@Configuration
public class RabbitConfig {

    @Bean
    public MessageConverter messageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory cf, MessageConverter converter) {
        RabbitTemplate t = new RabbitTemplate(cf);
        t.setMessageConverter(converter);
        t.setMandatory(true);
        t.setConfirmCallback((data, ack, cause) -> {
            if (!ack) {
                log.error("消息未被 Broker 确认 id={} cause={}", data == null ? null : data.getId(), cause);
            }
        });
        t.setReturnsCallback(r -> log.error("消息无法路由 rk={} reply={}", r.getRoutingKey(), r.getReplyText()));
        return t;
    }

    /**
     * 消费者专用的容器工厂：不做 JSON 自动转换，监听方法拿到原始 Message，在 ReliableConsumer 里自己解析。
     * 否则一条格式错误的"毒消息"会在进入业务代码之前就转换失败，绕过我们的重试 / 停车场逻辑被直接丢弃。
     */
    @Bean
    public SimpleRabbitListenerContainerFactory rawListenerFactory(SimpleRabbitListenerContainerFactoryConfigurer configurer,
                                                                   ConnectionFactory cf) {
        SimpleRabbitListenerContainerFactory f = new SimpleRabbitListenerContainerFactory();
        configurer.configure(f, cf);
        f.setMessageConverter(new SimpleMessageConverter());
        return f;
    }

    @Bean
    public TopicExchange ticketExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE).durable(true).build();
    }

    @Bean
    public Declarables consumerQueues(TopicExchange ticketExchange, @Value("${app.mq.retry-delay-ms}") int retryDelay) {
        Declarables d = new Declarables();
        for (String q : new String[]{Q_AI, Q_NOTIFY}) {
            Queue main = QueueBuilder.durable(q).build();
            Queue retry = QueueBuilder.durable(retryQueue(q))
                    .ttl(retryDelay)
                    .deadLetterExchange("")      // 默认交换机：按队列名直接投递
                    .deadLetterRoutingKey(q)     // TTL 到期后回到原队列
                    .build();
            d.getDeclarables().add(main);
            d.getDeclarables().add(retry);
            d.getDeclarables().add(BindingBuilder.bind(main).to(ticketExchange).with(RK_CREATED));
        }
        d.getDeclarables().add(QueueBuilder.durable(Q_PARKING).build());
        return d;
    }
}
