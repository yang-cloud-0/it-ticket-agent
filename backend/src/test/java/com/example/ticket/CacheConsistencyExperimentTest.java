package com.example.ticket;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.LockSupport;

/**
 * 缓存更新顺序对比实验（默认不跑）：
 * mvn test -Dgroups=experiment -Dsurefire.excludedGroups= -Dtest=CacheConsistencyExperimentTest
 *
 * <p>每轮：一个写线程把 title 从 v(i-1) 改成 v(i)，同时一个读线程按 Cache Aside 读（未命中读库后回填）。
 * 两个线程之间用随机的微小延迟错开，读线程在"读库"和"回填"之间人为放慢 0~3ms，
 * 模拟读请求比写请求慢的情况。结束后比较缓存和数据库，不一致记一次。
 * 这是注入延迟的模拟实验，数字反映的是相对差异，不代表线上真实概率。
 */
@Tag("experiment")
class CacheConsistencyExperimentTest extends IntegrationTestBase {
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    StringRedisTemplate redis;

    static final int ROUNDS = 500;
    static final String KEY = "exp:ticket:title";

    enum Strategy { DELETE_THEN_WRITE, WRITE_THEN_DELETE, WRITE_THEN_DOUBLE_DELETE }

    @Test
    void compareStrategies() {
        jdbc.update("INSERT INTO ticket(request_id, title, content, status, creator_id) VALUES ('exp-cache', 'v0', 'x', 'NEW', 6)");
        Long id = jdbc.queryForObject("SELECT id FROM ticket WHERE request_id = 'exp-cache'", Long.class);
        Map<Strategy, Integer> stale = new LinkedHashMap<>();
        for (Strategy s : Strategy.values()) {
            stale.put(s, run(s, id, new Random(42)));
        }
        System.out.println("【实测】缓存一致性对比（每种 " + ROUNDS + " 轮）");
        stale.forEach((s, n) -> System.out.printf("【实测】%s：不一致 %d 次（%.1f%%）%n", s, n, 100.0 * n / ROUNDS));
    }

    private int run(Strategy s, Long id, Random rnd) {
        int staleCount = 0;
        for (int i = 1; i <= ROUNDS; i++) {
            String oldV = "v" + (i - 1), newV = "v" + i;
            jdbc.update("UPDATE ticket SET title = ? WHERE id = ?", oldV, id);
            redis.delete(KEY);
            long writerDelay = rnd.nextInt(2000), readerDelay = rnd.nextInt(2000), fillDelay = rnd.nextInt(3000);
            CompletableFuture<Void> writer = CompletableFuture.runAsync(() -> {
                sleepMicros(writerDelay);
                switch (s) {
                    case DELETE_THEN_WRITE -> {
                        redis.delete(KEY);
                        jdbc.update("UPDATE ticket SET title = ? WHERE id = ?", newV, id);
                    }
                    case WRITE_THEN_DELETE -> {
                        jdbc.update("UPDATE ticket SET title = ? WHERE id = ?", newV, id);
                        redis.delete(KEY);
                    }
                    case WRITE_THEN_DOUBLE_DELETE -> {
                        jdbc.update("UPDATE ticket SET title = ? WHERE id = ?", newV, id);
                        redis.delete(KEY);
                        sleepMicros(5000); // 第二次删除的延迟 > 读库 + 回填的最大耗时
                        redis.delete(KEY);
                    }
                }
            });
            CompletableFuture<Void> reader = CompletableFuture.runAsync(() -> {
                sleepMicros(readerDelay);
                if (redis.opsForValue().get(KEY) == null) {
                    String fromDb = jdbc.queryForObject("SELECT title FROM ticket WHERE id = ?", String.class, id);
                    sleepMicros(fillDelay); // 读请求比写请求慢
                    redis.opsForValue().set(KEY, fromDb);
                }
            });
            CompletableFuture.allOf(writer, reader).join();
            String cached = redis.opsForValue().get(KEY);
            String db = jdbc.queryForObject("SELECT title FROM ticket WHERE id = ?", String.class, id);
            if (cached != null && !cached.equals(db)) {
                staleCount++;
            }
        }
        return staleCount;
    }

    private static void sleepMicros(long micros) {
        LockSupport.parkNanos(micros * 1000);
    }
}
