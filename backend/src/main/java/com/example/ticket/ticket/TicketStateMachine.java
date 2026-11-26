package com.example.ticket.ticket;

import com.example.ticket.common.BizException;
import com.example.ticket.common.ErrorCode;
import com.example.ticket.security.LoginUser;
import com.example.ticket.user.Role;
import org.springframework.stereotype.Component;

/**
 * 统一校验"能不能从 A 变成 B"以及"谁能做这一步"。
 * 规则集中在一处，新增状态或调整权限时只改这里，不会散落在各个接口里。
 */
@Component
public class TicketStateMachine {

    public void check(LoginUser user, Ticket t, TicketStatus target) {
        TicketStatus from = t.getStatus();
        if (!from.canTransitTo(target)) {
            throw new BizException(ErrorCode.ILLEGAL_STATUS, "不能从 " + from + " 变更为 " + target);
        }
        if (user.role() == Role.ADMIN) {
            return;
        }
        boolean creator = t.getCreatorId().equals(user.id());
        boolean assignee = user.id().equals(t.getAssigneeId());
        boolean allowed = switch (target) {
            case ASSIGNED -> false; // 只能走抢单 / 指派接口，那里有并发控制
            case CANCELLED, CLOSED, REOPENED -> creator;
            case IN_PROGRESS, RESOLVED -> assignee;
            default -> false;
        };
        if (!allowed) {
            throw new BizException(ErrorCode.FORBIDDEN, target == TicketStatus.ASSIGNED
                    ? "请使用抢单或指派接口" : "当前用户不能执行该操作");
        }
    }
}
