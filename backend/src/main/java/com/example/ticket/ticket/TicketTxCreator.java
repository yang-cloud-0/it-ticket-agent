package com.example.ticket.ticket;

import com.example.ticket.security.LoginUser;
import com.example.ticket.ticket.TicketDtos.CreateTicketRequest;
import com.example.ticket.mq.TicketCreatedEvent;
import com.example.ticket.sla.SlaService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 单独一个 Bean 负责"在事务里插入工单"。
 * 如果把 @Transactional 方法写在 TicketService 里再由 create() 内部调用，
 * 走的是 this 调用、绕过了 Spring 代理，事务不会生效——这是 @Transactional 最常见的失效场景。
 */
@Component
@RequiredArgsConstructor
public class TicketTxCreator {
    private final TicketMapper ticketMapper;
    private final ApplicationEventPublisher events;
    private final SlaService slaService;

    @Transactional
    public Ticket insert(LoginUser user, CreateTicketRequest req) {
        Ticket t = new Ticket();
        t.setRequestId(req.requestId());
        t.setTitle(req.title().trim());
        t.setContent(req.content().trim());
        t.setCategory(req.category());
        t.setPriority(req.priority() == null ? "P3" : req.priority());
        t.setStatus(TicketStatus.NEW);
        t.setCreatorId(user.id());
        t.setSlaDeadline(slaService.deadlineFor(t.getPriority(), LocalDateTime.now()));
        ticketMapper.insert(t);
        // 只是登记一个事件，真正发 MQ 在 TicketEventRelay 里、事务提交之后
        events.publishEvent(new TicketCreatedEvent(t.getId(), user.id(), t.getPriority(), t.getSlaDeadline()));
        return ticketMapper.selectById(t.getId());
    }
}
