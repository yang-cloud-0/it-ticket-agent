package com.example.ticket;

import com.example.ticket.ratelimit.RedisRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@TestPropertySource(properties = "app.rate-limit.create-per-minute=5")
class RateLimitTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;
    @Autowired
    RedisRateLimiter limiter;

    @Test
    void sixthSubmitInOneMinuteIs429() throws Exception {
        String token = TestAuth.login(mvc, "emp2");
        List<Integer> codes = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            codes.add(mvc.perform(post("/api/tickets").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"requestId\":\"" + UUID.randomUUID() + "\",\"title\":\"限流\",\"content\":\"第" + i + "次\"}"))
                    .andReturn().getResponse().getStatus());
        }
        System.out.println("【实测】1 秒内连发 20 次提单：" + codes);
        assertThat(codes.subList(0, 5)).containsOnly(200);
        assertThat(codes.subList(5, 20)).containsOnly(429);
    }

    @Test
    void windowSlides() throws Exception {
        String key = "rl:test:" + UUID.randomUUID();
        assertThat(limiter.tryAcquire(key, 2, 300)).isTrue();
        assertThat(limiter.tryAcquire(key, 2, 300)).isTrue();
        assertThat(limiter.tryAcquire(key, 2, 300)).isFalse();
        Thread.sleep(350); // 窗口滑过之后恢复
        assertThat(limiter.tryAcquire(key, 2, 300)).isTrue();
    }
}
