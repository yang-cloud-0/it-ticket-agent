package com.example.ticket;

import com.example.ticket.common.BizException;
import com.example.ticket.security.LoginUser;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketStateMachine;
import com.example.ticket.ticket.TicketStatus;
import com.example.ticket.user.Role;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 纯单元测试：不起 Spring 容器，毫秒级。 */
class TicketStateMachineTest {
    final TicketStateMachine sm = new TicketStateMachine();
    final LoginUser creator = new LoginUser(1L, "emp1", Role.EMPLOYEE, null);
    final LoginUser agent = new LoginUser(2L, "agent", Role.AGENT, "NETWORK");
    final LoginUser otherAgent = new LoginUser(3L, "agent2", Role.AGENT, "NETWORK");

    Ticket ticket(TicketStatus s) {
        Ticket t = new Ticket();
        t.setStatus(s);
        t.setCreatorId(1L);
        t.setAssigneeId(2L);
        return t;
    }

    @Test
    void illegalTransitionIsRejected() {
        assertThatThrownBy(() -> sm.check(agent, ticket(TicketStatus.NEW), TicketStatus.RESOLVED))
                .isInstanceOf(BizException.class).hasMessageContaining("不能从 NEW 变更为 RESOLVED");
        assertThatThrownBy(() -> sm.check(creator, ticket(TicketStatus.CLOSED), TicketStatus.REOPENED))
                .isInstanceOf(BizException.class);
    }

    @Test
    void onlyAssigneeResolvesAndOnlyCreatorCloses() {
        assertThatCode(() -> sm.check(agent, ticket(TicketStatus.IN_PROGRESS), TicketStatus.RESOLVED)).doesNotThrowAnyException();
        assertThatThrownBy(() -> sm.check(otherAgent, ticket(TicketStatus.IN_PROGRESS), TicketStatus.RESOLVED))
                .hasMessageContaining("不能执行");
        assertThatCode(() -> sm.check(creator, ticket(TicketStatus.RESOLVED), TicketStatus.REOPENED)).doesNotThrowAnyException();
        assertThatThrownBy(() -> sm.check(agent, ticket(TicketStatus.RESOLVED), TicketStatus.CLOSED))
                .hasMessageContaining("不能执行");
    }

    @Test
    void assignedOnlyViaClaimApi() {
        assertThatThrownBy(() -> sm.check(agent, ticket(TicketStatus.NEW), TicketStatus.ASSIGNED))
                .hasMessageContaining("抢单");
    }
}
