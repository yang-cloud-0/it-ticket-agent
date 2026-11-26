package com.example.ticket.ticket;

import com.example.ticket.cache.TicketCacheService;
import com.example.ticket.common.BizException;
import com.example.ticket.common.ErrorCode;
import com.example.ticket.security.LoginUser;
import com.example.ticket.user.Role;
import com.example.ticket.user.User;
import com.example.ticket.user.UserMapper;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 抢单与指派。两层并发控制，各管一件事：
 * <ul>
 *   <li>Redisson 分布式锁：多实例部署时，同一张单同一时刻只有一个请求进入"读-判断-写"，
 *       其余请求立刻失败返回，不去数据库排队；</li>
 *   <li>version 乐观锁：兜底正确性。锁可能因为租约到期、Redis 主从切换而失效，
 *       管理员指派也不经过这把锁，最终以数据库 version 判定谁成功。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class TicketAssignService {
    private final TicketMapper ticketMapper;
    private final UserMapper userMapper;
    private final RedissonClient redisson;
    private final TicketCacheService cache;
    private final org.springframework.context.ApplicationEventPublisher events;

    public Ticket claim(LoginUser agent, Long id) {
        RLock lock = redisson.getLock("lock:ticket:" + id);
        boolean locked;
        try {
            // waitTime=0：抢不到锁说明别人正在抢，直接告诉用户，不排队；不传 leaseTime 以启用看门狗自动续期
            locked = lock.tryLock(0, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(ErrorCode.CONFLICT, "抢单被中断");
        }
        if (!locked) {
            throw new BizException(ErrorCode.CONFLICT, "该工单正在被其他坐席抢单");
        }
        try {
            return assign(id, agent.id());
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /** 管理员指派：不加分布式锁，只靠乐观锁。 */
    public Ticket adminAssign(Long id, Long assigneeId) {
        User u = userMapper.selectById(assigneeId);
        if (u == null || u.getRole() != Role.AGENT) {
            throw new BizException(ErrorCode.BAD_REQUEST, "只能指派给坐席");
        }
        return assign(id, assigneeId);
    }

    private Ticket assign(Long id, Long assigneeId) {
        Ticket t = ticketMapper.selectById(id);
        if (t == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        }
        if (!t.getStatus().canTransitTo(TicketStatus.ASSIGNED)) {
            throw new BizException(ErrorCode.CONFLICT, "工单已被处理，当前状态 " + t.getStatus());
        }
        t.setAssigneeId(assigneeId);
        t.setStatus(TicketStatus.ASSIGNED);
        // 单条 UPDATE 自身是原子的，这里不需要 @Transactional
        if (ticketMapper.updateById(t) == 0) {
            throw new BizException(ErrorCode.CONFLICT, "工单已被其他坐席抢走");
        }
        cache.evictAfterWrite(id);
        events.publishEvent(new TicketChangedEvent(id, "assigned"));
        return ticketMapper.selectById(id);
    }
}
