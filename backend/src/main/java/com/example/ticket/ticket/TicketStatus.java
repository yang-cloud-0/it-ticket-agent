package com.example.ticket.ticket;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 工单状态与合法流转。所有状态变更都必须经过 {@link TicketStateMachine} 校验，
 * 不允许在业务代码里直接 setStatus。
 *
 * <pre>
 * NEW ──抢单/指派──▶ ASSIGNED ──▶ IN_PROGRESS ──▶ RESOLVED ──▶ CLOSED
 *  │                   │                ▲             │
 *  └──────▶ CANCELLED ◀┘                └── REOPENED ◀┘
 * </pre>
 */
public enum TicketStatus {
    NEW, ASSIGNED, IN_PROGRESS, RESOLVED, CLOSED, REOPENED, CANCELLED;

    private static final Map<TicketStatus, Set<TicketStatus>> NEXT = Map.of(
            NEW, EnumSet.of(ASSIGNED, CANCELLED),
            ASSIGNED, EnumSet.of(IN_PROGRESS, CANCELLED),
            IN_PROGRESS, EnumSet.of(RESOLVED),
            RESOLVED, EnumSet.of(CLOSED, REOPENED),
            REOPENED, EnumSet.of(IN_PROGRESS),
            CLOSED, EnumSet.noneOf(TicketStatus.class),
            CANCELLED, EnumSet.noneOf(TicketStatus.class));

    public boolean canTransitTo(TicketStatus target) {
        return NEXT.get(this).contains(target);
    }

    public boolean isOpen() {
        return this != CLOSED && this != CANCELLED && this != RESOLVED;
    }
}
