package com.example.ticket.ticket;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.ticket.common.BizException;
import com.example.ticket.common.ErrorCode;
import com.example.ticket.common.PageResult;
import com.example.ticket.security.LoginUser;
import com.example.ticket.ticket.TicketDtos.CreateTicketRequest;
import com.example.ticket.ticket.TicketDtos.TicketQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TicketService {
    private final TicketMapper ticketMapper;

    @Transactional
    public Ticket create(LoginUser user, CreateTicketRequest req) {
        Ticket t = new Ticket();
        t.setTitle(req.title().trim());
        t.setContent(req.content().trim());
        t.setCategory(req.category());
        t.setPriority(req.priority() == null ? "P3" : req.priority());
        t.setStatus(TicketStatus.NEW);
        t.setCreatorId(user.id());
        ticketMapper.insert(t);
        return ticketMapper.selectById(t.getId());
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
        Ticket t = ticketMapper.selectById(id);
        if (t == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        }
        checkVisible(user, t);
        return t;
    }

    static void checkVisible(LoginUser user, Ticket t) {
        // 员工看别人的工单时返回 404 而不是 403：不暴露"这个 id 存在"这一信息
        if (user.isEmployee() && !t.getCreatorId().equals(user.id())) {
            throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        }
    }
}
