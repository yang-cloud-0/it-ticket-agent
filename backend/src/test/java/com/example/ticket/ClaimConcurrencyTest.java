package com.example.ticket;

import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class ClaimConcurrencyTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;
    @Autowired
    TicketMapper mapper;

    @Test
    void fourAgentsClaimSameTicketOnlyOneWins() throws Exception {
        long id = TestTickets.create(mvc, TestAuth.login(mvc, "emp1"), "显示器不亮", "工位 A-12");
        List<String> agents = List.of("agent_net", "agent_acc", "agent_hw", "agent_sw");
        List<String> tokens = new ArrayList<>();
        for (String a : agents) {
            tokens.add(TestAuth.login(mvc, a));
        }
        ExecutorService pool = Executors.newFixedThreadPool(agents.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> fs = new ArrayList<>();
        for (String token : tokens) {
            fs.add(pool.submit(() -> {
                start.await();
                return mvc.perform(post("/api/tickets/" + id + "/claim").header("Authorization", token))
                        .andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> f : fs) {
            codes.add(f.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();
        System.out.println("【实测】4 个坐席同时抢单，返回码：" + codes);
        assertThat(codes.stream().filter(c -> c == 200).count()).isEqualTo(1);
        assertThat(codes.stream().filter(c -> c == 409).count()).isEqualTo(3);
        Ticket t = mapper.selectById(id);
        assertThat(t.getAssigneeId()).isNotNull();
        assertThat(t.getVersion()).isEqualTo(1);
    }

    @Test
    void optimisticLockRejectsStaleUpdateWithoutRedisLock() {
        Ticket t = new Ticket();
        t.setRequestId(java.util.UUID.randomUUID().toString());
        t.setTitle("乐观锁");
        t.setContent("x");
        t.setPriority("P3");
        t.setStatus(com.example.ticket.ticket.TicketStatus.NEW);
        t.setCreatorId(6L);
        mapper.insert(t);
        Ticket a = mapper.selectById(t.getId());
        Ticket b = mapper.selectById(t.getId()); // 两个请求读到同一个版本
        a.setAssigneeId(2L);
        b.setAssigneeId(3L);
        assertThat(mapper.updateById(a)).isEqualTo(1);
        assertThat(mapper.updateById(b)).isZero(); // 版本号已变，后到者更新 0 行
        assertThat(mapper.selectById(t.getId()).getAssigneeId()).isEqualTo(2L);
    }
}
