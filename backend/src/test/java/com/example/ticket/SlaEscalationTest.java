package com.example.ticket;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ticket.notify.Notification;
import com.example.ticket.notify.NotificationMapper;
import com.example.ticket.sla.SlaMessage;
import com.example.ticket.sla.SlaService;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 测试配置里所有优先级的 SLA 都是 2 秒。 */
class SlaEscalationTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;
    @Autowired
    TicketMapper ticketMapper;
    @Autowired
    NotificationMapper notificationMapper;
    @Autowired
    SlaService slaService;

    @Test
    void unresolvedTicketIsEscalatedAfterTtlViaDeadLetter() throws Exception {
        long id = TestTickets.create(mvc, TestAuth.login(mvc, "emp1"), "共享盘打不开", "财务部共享盘访问拒绝");
        assertThat(ticketMapper.selectById(id).getPriority()).isEqualTo("P3");
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            Ticket t = ticketMapper.selectById(id);
            assertThat(t.getEscalateCount()).isGreaterThanOrEqualTo(1);
            assertThat(t.getPriority()).isIn("P2", "P1");
        });
        assertThat(notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getTicketId, id).eq(Notification::getUserId, 1L))).isGreaterThanOrEqualTo(1);
    }

    @Test
    void resolvedTicketIsNotEscalated() throws Exception {
        long id = TestTickets.create(mvc, TestAuth.login(mvc, "emp2"), "鼠标失灵", "无线鼠标");
        String agent = TestAuth.login(mvc, "agent_hw");
        mvc.perform(post("/api/tickets/" + id + "/claim").header("Authorization", agent));
        for (String s : new String[]{"IN_PROGRESS", "RESOLVED"}) {
            mvc.perform(patch("/api/tickets/" + id + "/status").header("Authorization", agent)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"target\":\"" + s + "\"}"));
        }
        Thread.sleep(4000); // 等过 SLA 到期时间
        Ticket t = ticketMapper.selectById(id);
        assertThat(t.getEscalateCount()).isZero();
        assertThat(t.getPriority()).isEqualTo("P3");
    }

    @Test
    void staleTimerMessageIsIgnored() throws Exception {
        long id = TestTickets.create(mvc, TestAuth.login(mvc, "emp1"), "重复计时", "x");
        Ticket t = ticketMapper.selectById(id);
        // 消息里的截止时间和工单当前的不一致（例如优先级被人工改过）→ 忽略
        assertThat(slaService.onExpired(new SlaMessage(id, "P3", t.getSlaDeadline().minusMinutes(5)))).isFalse();
    }
}
