package com.example.ticket;

import com.example.ticket.mq.MqNames;
import com.example.ticket.mq.ReliableConsumer;
import com.example.ticket.notify.Notification;
import com.example.ticket.notify.NotificationMapper;
import com.example.ticket.ticket.TicketMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class MqFlowTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;
    @Autowired
    TicketMapper ticketMapper;
    @Autowired
    NotificationMapper notificationMapper;
    @Autowired
    ReliableConsumer reliable;
    @Autowired
    RabbitTemplate rabbit;

    @Test
    void createdTicketIsClassifiedAndNotifiedAsynchronously() throws Exception {
        long id = TestTickets.create(mvc, TestAuth.login(mvc, "emp1"), "VPN 连不上", "在家连公司 VPN 一直超时");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(ticketMapper.selectById(id).getCategory()).isEqualTo("NETWORK");
            assertThat(notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                    .eq(Notification::getTicketId, id))).isEqualTo(1);
        });
    }

    @Test
    void duplicateMessageIsProcessedOnce() {
        AtomicInteger calls = new AtomicInteger();
        Message msg = MessageBuilder.withBody("{}".getBytes()).setMessageId(UUID.randomUUID().toString()).build();
        reliable.consume("test.queue", msg, calls::incrementAndGet);
        reliable.consume("test.queue", msg, calls::incrementAndGet); // Broker 重复投递同一条
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void failingMessageIsRetriedThenParked() {
        // 构造一条消费者会解析失败的消息：重试 2 次（测试配置）后进入停车场
        String messageId = UUID.randomUUID().toString();
        rabbit.send(MqNames.EXCHANGE, MqNames.RK_CREATED,
                MessageBuilder.withBody("not-json".getBytes()).setMessageId(messageId).build());
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            Message parked = rabbit.receive(MqNames.Q_PARKING, 200);
            assertThat(parked).isNotNull();
            assertThat(parked.getMessageProperties().getMessageId()).isEqualTo(messageId);
            assertThat((Integer) parked.getMessageProperties().getHeader(MqNames.HEADER_RETRY)).isEqualTo(2);
        });
    }
}
