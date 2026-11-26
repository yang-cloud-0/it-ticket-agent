package com.example.ticket.sla;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ticket.cache.TicketCacheService;
import com.example.ticket.notify.Notification;
import com.example.ticket.notify.NotificationMapper;
import com.example.ticket.oplog.OpLogMapper;
import com.example.ticket.oplog.OpLogRecord;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import com.example.ticket.user.Role;
import com.example.ticket.user.User;
import com.example.ticket.user.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class SlaService {
    private final SlaProperties sla;
    private final RabbitTemplate rabbit;
    private final TicketMapper ticketMapper;
    private final UserMapper userMapper;
    private final NotificationMapper notificationMapper;
    private final OpLogMapper opLogMapper;
    private final TicketCacheService cache;

    public LocalDateTime deadlineFor(String priority, LocalDateTime from) {
        return from.plus(sla.of(priority)).truncatedTo(ChronoUnit.SECONDS);
    }

    /** 开始计时：发一条消息到对应优先级的延时队列。 */
    public void arm(Long ticketId, String priority, LocalDateTime deadline) {
        rabbit.convertAndSend("", SlaMqConfig.delayQueue(priority), new SlaMessage(ticketId, priority, deadline), m -> {
            m.getMessageProperties().setMessageId(UUID.randomUUID().toString());
            return m;
        });
    }

    /**
     * 到期处理：仍未解决就把优先级提一级、通知管理员，并按新优先级重新计时；已经是 P1 的只通知不再计时。
     * 用带条件的 UPDATE（WHERE sla_deadline = 消息里的 deadline），并发或重复消息只会升级一次。
     */
    @Transactional
    public boolean onExpired(SlaMessage m) {
        Ticket t = ticketMapper.selectById(m.ticketId());
        if (t == null || !t.getStatus().isOpen() || t.getSlaDeadline() == null || !t.getSlaDeadline().equals(m.deadline())) {
            return false;
        }
        String next = SlaProperties.raise(t.getPriority());
        LocalDateTime nextDeadline = deadlineFor(next, LocalDateTime.now());
        boolean rearm = !"P1".equals(t.getPriority());
        int updated = ticketMapper.escalate(t.getId(), m.deadline(), next, rearm ? nextDeadline : null);
        if (updated == 0) {
            return false;
        }
        String content = "工单 #" + t.getId() + " 超过 SLA 仍未解决，优先级 " + t.getPriority() + " → " + next;
        for (User admin : userMapper.selectList(new LambdaQueryWrapper<User>().eq(User::getRole, Role.ADMIN))) {
            Notification n = new Notification();
            n.setUserId(admin.getId());
            n.setTicketId(t.getId());
            n.setContent(content);
            notificationMapper.insert(n);
        }
        OpLogRecord log = new OpLogRecord();
        log.setAction("SLA 超时升级");
        log.setTicketId(t.getId());
        log.setUsername("system");
        log.setSuccess(true);
        log.setMessage(content);
        log.setCostMs(0);
        opLogMapper.insert(log);
        cache.evictAfterWrite(t.getId());
        if (rearm) {
            arm(t.getId(), next, nextDeadline);
        }
        return true;
    }
}
