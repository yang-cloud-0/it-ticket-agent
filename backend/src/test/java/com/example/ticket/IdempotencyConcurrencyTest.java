package com.example.ticket;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 并发幂等：10 个线程用同一个 requestId 同时提交。
 * 期望：库里只有 1 条；拿到 200 的请求返回的都是同一张工单，其余返回 409「请求处理中」。
 */
class IdempotencyConcurrencyTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    StringRedisTemplate redis;

    private MvcResult submit(String token, String requestId) throws Exception {
        return mvc.perform(post("/api/tickets").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"" + requestId + "\",\"title\":\"重复提交测试\",\"content\":\"连点了 10 次提交\"}")).andReturn();
    }

    @Test
    void tenConcurrentSubmitsCreateExactlyOneTicket() throws Exception {
        String token = TestAuth.login(mvc, "emp1");
        String requestId = UUID.randomUUID().toString();
        int n = 10;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcResult>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return submit(token, requestId);
            }));
        }
        start.countDown();
        List<MvcResult> results = new ArrayList<>();
        for (Future<MvcResult> f : futures) {
            results.add(f.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();

        Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM ticket WHERE request_id = ?", Integer.class, requestId);
        long ok = results.stream().filter(r -> r.getResponse().getStatus() == 200).count();
        long conflict = results.stream().filter(r -> r.getResponse().getStatus() == 409).count();
        Set<String> ids = results.stream().filter(r -> r.getResponse().getStatus() == 200)
                .map(r -> body(r).replaceAll(".*?\"id\":(\\d+).*", "$1")).collect(Collectors.toSet());
        System.out.printf("【实测】10 并发同 requestId：入库 %d 条，200=%d，409=%d%n", rows, ok, conflict);

        assertThat(rows).isEqualTo(1);
        assertThat(ok + conflict).isEqualTo(n);
        assertThat(ids).hasSize(1);
    }

    @Test
    void uniqueIndexCatchesDuplicateWhenRedisKeyIsGone() throws Exception {
        String token = TestAuth.login(mvc, "emp2");
        String requestId = UUID.randomUUID().toString();
        String first = body(submit(token, requestId));
        redis.delete("idem:ticket:7:" + requestId); // 模拟键过期 / Redis 重启丢数据
        String second = body(submit(token, requestId));
        assertThat(second.replaceAll(".*?\"id\":(\\d+).*", "$1")).isEqualTo(first.replaceAll(".*?\"id\":(\\d+).*", "$1"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ticket WHERE request_id = ?", Integer.class, requestId)).isEqualTo(1);
    }

    private static String body(MvcResult r) {
        try {
            return r.getResponse().getContentAsString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
