package com.example.ticket;

import com.example.ticket.cache.TicketCacheService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class TicketCacheTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;
    @Autowired
    StringRedisTemplate redis;

    @Test
    void detailIsCachedAndEvictedAfterWrite() throws Exception {
        long id = TestTickets.create(mvc, TestAuth.login(mvc, "emp1"), "Outlook 收不到邮件", "从昨天下午开始");
        String agent = TestAuth.login(mvc, "agent_sw");
        mvc.perform(get("/api/tickets/" + id).header("Authorization", agent)).andExpect(jsonPath("$.data.status").value("NEW"));
        assertThat(redis.hasKey(TicketCacheService.key(id))).isTrue(); // 读后回填

        mvc.perform(post("/api/tickets/" + id + "/claim").header("Authorization", agent));
        assertThat(redis.hasKey(TicketCacheService.key(id))).isFalse(); // 提交后删除
        mvc.perform(get("/api/tickets/" + id).header("Authorization", agent)).andExpect(jsonPath("$.data.status").value("ASSIGNED"));
    }

    @Test
    void missingTicketIsCachedAsNullMarker() throws Exception {
        mvc.perform(get("/api/tickets/987654").header("Authorization", TestAuth.login(mvc, "admin")))
                .andExpect(jsonPath("$.code").value(40400));
        assertThat(redis.opsForValue().get(TicketCacheService.key(987654L))).isEqualTo("__NULL__");
    }

    @Test
    void secondDeleteRemovesValueRefilledAfterFirstDelete() throws Exception {
        long id = TestTickets.create(mvc, TestAuth.login(mvc, "emp1"), "双删", "x");
        String agent = TestAuth.login(mvc, "agent_net");
        mvc.perform(post("/api/tickets/" + id + "/claim").header("Authorization", agent));
        // 模拟：第一次删除之后，一个慢读请求把旧值回填进了缓存
        redis.opsForValue().set(TicketCacheService.key(id), "{\"id\":" + id + ",\"status\":\"NEW\"}");
        await().atMost(java.time.Duration.ofSeconds(3)).until(() -> !redis.hasKey(TicketCacheService.key(id)));
    }
}
