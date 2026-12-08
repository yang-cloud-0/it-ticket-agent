package com.example.ticket;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.ticket.ai.LlmClient;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import com.example.ticket.ticket.TicketStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 处理建议接口：权限 + 不配模型时的降级（真实 MySQL / Redis / RabbitMQ 容器）。 */
class TicketAssistApiTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;
    @Autowired
    TicketMapper ticketMapper;
    @MockitoBean
    LlmClient llm;

    @Test
    void onlyAgentsCanAskAndWithoutModelTheyStillGetKbAndSimilarTickets() throws Exception {
        when(llm.available()).thenReturn(false);
        String emp = TestAuth.login(mvc, "emp1");
        long old = TestTickets.create(mvc, emp, "VPN 一直超时", "在家连公司 VPN 超时，后来切换接入点好了");
        ticketMapper.update(null, new LambdaUpdateWrapper<Ticket>().eq(Ticket::getId, old)
                .set(Ticket::getStatus, TicketStatus.RESOLVED).set(Ticket::getResolvedAt, LocalDateTime.now()));
        long now = TestTickets.create(mvc, emp, "VPN 连不上", "出差酒店里 VPN 连接超时");

        mvc.perform(post("/api/tickets/" + now + "/assist").header("Authorization", emp))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/tickets/" + now + "/assist").header("Authorization", TestAuth.login(mvc, "agent_net")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("RETRIEVAL_ONLY"))
                .andExpect(jsonPath("$.data.citations[0].id").value(startsWith("KB-01#")))
                .andExpect(jsonPath("$.data.citations[*].id").value(hasItem("T-" + old)))
                .andExpect(jsonPath("$.data.citations[*].id").value(not(hasItem("T-" + now))));
    }
}
