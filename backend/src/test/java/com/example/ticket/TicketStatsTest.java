package com.example.ticket;

import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import com.example.ticket.ticket.TicketStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TicketStatsTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;
    @Autowired
    TicketMapper mapper;
    @Autowired
    JdbcTemplate jdbc;

    private long insert(TicketStatus s, String created, String resolved, long assignee) {
        Ticket t = new Ticket();
        t.setRequestId(java.util.UUID.randomUUID().toString());
        t.setTitle("统计口径样例");
        t.setContent("x");
        t.setStatus(s);
        t.setPriority("P3");
        t.setCreatorId(6L);
        t.setAssigneeId(assignee);
        mapper.insert(t);
        jdbc.update("UPDATE ticket SET created_at = ?, resolved_at = ? WHERE id = ?", created, resolved, t.getId());
        return t.getId();
    }

    @Test
    void resolvedCountUsesResolvedAtNotCreatedAt() throws Exception {
        // 5 张 2025-12 创建、2026-01-05 才解决的工单（模拟跨月、重开后再解决）→ 应计入 1 月
        for (int i = 0; i < 5; i++) {
            insert(TicketStatus.CLOSED, "2025-12-30 10:00:00", "2026-01-05 10:00:00", 2L);
        }
        // 1 张 1 月创建但还没解决 → 不计入
        insert(TicketStatus.IN_PROGRESS, "2026-01-03 10:00:00", null, 2L);
        mvc.perform(get("/api/tickets/stats?from=2026-01-01&to=2026-01-31").header("Authorization", TestAuth.login(mvc, "admin")))
                .andExpect(jsonPath("$.data.resolved").value(5))
                .andExpect(jsonPath("$.data.avgResolveMinutes").value(6 * 24 * 60.0));
    }

    @Test
    void statusApiFollowsStateMachine() throws Exception {
        long id = insert(TicketStatus.IN_PROGRESS, "2026-02-01 10:00:00", null, 2L); // 指派给 agent_net(id=2)
        String agent = TestAuth.login(mvc, "agent_net");
        mvc.perform(patch("/api/tickets/" + id + "/status").header("Authorization", agent)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"target\":\"CLOSED\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(40901));
        mvc.perform(patch("/api/tickets/" + id + "/status").header("Authorization", agent)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"target\":\"RESOLVED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.resolvedAt").isNotEmpty());
    }
}
