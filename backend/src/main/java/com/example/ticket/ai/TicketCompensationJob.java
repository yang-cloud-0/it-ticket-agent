package com.example.ticket.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ticket.mq.TicketCreatedMessage;
import com.example.ticket.mq.TicketEventRelay;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 兜底补偿：AFTER_COMMIT 发消息之前进程挂了、或者消息进了停车场，工单会一直停在 ai_status = PENDING。
 * 每分钟扫一次超过 2 分钟仍未分类的工单，重新发消息；消费端是幂等的，重复发送不会造成重复写。
 * （更彻底的做法是事务外发件箱 Outbox 表，这里作为已知改进点。）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TicketCompensationJob {
    private final TicketMapper ticketMapper;
    private final TicketEventRelay relay;

    @Scheduled(fixedDelayString = "${app.ai.compensation-interval-ms:60000}", initialDelay = 30000)
    public void republishStuck() {
        List<Ticket> stuck = ticketMapper.selectList(new LambdaQueryWrapper<Ticket>()
                .eq(Ticket::getAiStatus, "PENDING")
                .lt(Ticket::getCreatedAt, LocalDateTime.now().minusMinutes(2))
                .last("LIMIT 100"));
        for (Ticket t : stuck) {
            relay.publish(new TicketCreatedMessage(t.getId(), t.getCreatorId(), t.getPriority()));
        }
        if (!stuck.isEmpty()) {
            log.warn("补发 {} 张未分类工单的消息", stuck.size());
        }
    }
}
