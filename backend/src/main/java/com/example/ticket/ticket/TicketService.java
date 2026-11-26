package com.example.ticket.ticket;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.ticket.cache.TicketCacheService;
import com.example.ticket.common.BizException;
import com.example.ticket.common.ErrorCode;
import com.example.ticket.common.PageResult;
import com.example.ticket.idempotent.IdempotencyGuard;
import com.example.ticket.security.LoginUser;
import com.example.ticket.ticket.TicketDtos.CreateTicketRequest;
import com.example.ticket.ticket.TicketDtos.TicketQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class TicketService {
    private final TicketMapper ticketMapper;
    private final TicketStateMachine stateMachine;
    private final IdempotencyGuard idempotency;
    private final TicketTxCreator txCreator;
    private final TicketCacheService cache;
    private final org.springframework.context.ApplicationEventPublisher events;
    private static final Duration IDEMPOTENT_TTL = Duration.ofSeconds(60);

    /**
     * 提交工单（幂等）。注意这里不加 @Transactional：
     * Redis 的加锁 / 释放要包在事务外面，否则事务还没提交就把键改成"已完成"，别的请求会读到一个还查不到的 id。
     */
    public Ticket create(LoginUser user, CreateTicketRequest req) {
        String key = "idem:ticket:" + user.id() + ":" + req.requestId();
        IdempotencyGuard.Acquire acquire = idempotency.tryAcquire(key, IDEMPOTENT_TTL);
        if (acquire instanceof IdempotencyGuard.Processing) {
            throw new BizException(ErrorCode.CONFLICT, "请求处理中，请勿重复提交");
        }
        if (acquire instanceof IdempotencyGuard.Done done) {
            return ticketMapper.selectById(done.resultId());
        }
        try {
            Ticket t = txCreator.insert(user, req);
            idempotency.markDone(key, t.getId(), IDEMPOTENT_TTL);
            return t;
        } catch (DuplicateKeyException e) {
            // 第三层：Redis 键已过期或 Redis 降级，唯一索引拦住了重复插入 → 返回已存在的那张
            Ticket existing = ticketMapper.selectOne(new LambdaQueryWrapper<Ticket>()
                    .eq(Ticket::getCreatorId, user.id()).eq(Ticket::getRequestId, req.requestId()));
            idempotency.markDone(key, existing.getId(), IDEMPOTENT_TTL);
            return existing;
        } catch (RuntimeException e) {
            idempotency.release(key);
            throw e;
        }
    }

    /** 数据权限：员工只能查到自己提交的工单；坐席和管理员可以查全部。 */
    public PageResult<Ticket> page(LoginUser user, TicketQuery q) {
        LambdaQueryWrapper<Ticket> w = new LambdaQueryWrapper<Ticket>()
                .eq(user.isEmployee(), Ticket::getCreatorId, user.id())
                .eq(q.status() != null, Ticket::getStatus, q.status())
                .eq(q.category() != null, Ticket::getCategory, q.category())
                .eq(q.assigneeId() != null, Ticket::getAssigneeId, q.assigneeId())
                .orderByDesc(Ticket::getId);
        return PageResult.of(ticketMapper.selectPage(new Page<>(q.pageOrDefault(), q.sizeOrDefault()), w));
    }

    public Ticket detail(LoginUser user, Long id) {
        Ticket t = cache.get(id);
        if (t == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        }
        checkVisible(user, t);
        return t;
    }

    @Transactional
    public Ticket changeStatus(LoginUser user, Long id, TicketStatus target) {
        Ticket t = detail(user, id);
        stateMachine.check(user, t, target);
        if (ticketMapper.casStatus(id, t.getStatus(), target) == 0) {
            throw new BizException(ErrorCode.CONFLICT); // 读到之后、更新之前被别人改了（也可能是缓存里的旧状态）
        }
        cache.evictAfterWrite(id);
        events.publishEvent(new TicketChangedEvent(id, "status:" + target));
        return ticketMapper.selectById(id);
    }

    public Map<String, Object> stats(LocalDate from, LocalDate to) {
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay(); // 左闭右开，包含 to 当天
        Map<String, Object> resolved = ticketMapper.resolvedStats(start, end);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", from);
        out.put("to", to);
        out.put("resolved", resolved.get("resolved"));
        out.put("avgResolveMinutes", resolved.get("avgMinutes"));
        out.put("createdByCategory", ticketMapper.countByCategory(start, end));
        return out;
    }

    static void checkVisible(LoginUser user, Ticket t) {
        // 员工看别人的工单时返回 404 而不是 403：不暴露"这个 id 存在"这一信息
        if (user.isEmployee() && !t.getCreatorId().equals(user.id())) {
            throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        }
    }
}
