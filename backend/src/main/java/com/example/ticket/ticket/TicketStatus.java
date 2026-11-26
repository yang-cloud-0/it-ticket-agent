package com.example.ticket.ticket;

/** 工单状态（流转规则在后续提交的状态机里统一校验）。 */
public enum TicketStatus {
    NEW, ASSIGNED, IN_PROGRESS, RESOLVED, CLOSED, REOPENED, CANCELLED
}
