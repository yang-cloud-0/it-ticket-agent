package com.example.ticket.mq;

import com.example.ticket.sla.SlaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * 事务提交后再发 MQ（AFTER_COMMIT）：
 * <ul>
 *   <li>如果在事务里直接发，事务回滚了消息却已经发出，消费者会查到一张不存在的工单；</li>
 *   <li>也不能在事务里直接调大模型：一次调用几秒，期间一直占着数据库连接，并发一高连接池就会被占满。</li>
 * </ul>
 * 剩下的风险是"提交成功但发消息前进程挂了"，由 TicketCompensationJob 定时补发兜底。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TicketEventRelay {
    private final RabbitTemplate rabbitTemplate;
    private final SlaService slaService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCreated(TicketCreatedEvent e) {
        publish(new TicketCreatedMessage(e.ticketId(), e.creatorId(), e.priority()));
        try {
            slaService.arm(e.ticketId(), e.priority(), e.slaDeadline());
        } catch (Exception ex) {
            log.error("SLA 计时消息发送失败 ticketId={}", e.ticketId(), ex);
        }
    }

    public void publish(TicketCreatedMessage msg) {
        String messageId = UUID.randomUUID().toString();
        try {
            rabbitTemplate.convertAndSend(MqNames.EXCHANGE, MqNames.RK_CREATED, msg, m -> {
                m.getMessageProperties().setMessageId(messageId); // 消费端按它做幂等
                return m;
            }, new CorrelationData(messageId));
        } catch (Exception ex) {
            log.error("发送工单创建消息失败 ticketId={}，等待补偿任务重发", msg.ticketId(), ex);
        }
    }
}
