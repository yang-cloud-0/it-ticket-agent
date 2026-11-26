package com.example.ticket.idempotent;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * 提交幂等的 Redis 层：SET key PENDING NX EX 60。
 *
 * <p>三层防重：
 * <ol>
 *   <li>前端每次打开表单生成一个 requestId，提交时按钮置灰；</li>
 *   <li>这里的 SET NX：同一 requestId 只有第一个请求能拿到"处理权"，其余直接返回，不进数据库；</li>
 *   <li>数据库唯一索引 (creator_id, request_id)：Redis 键过期或 Redis 不可用时的最后防线。</li>
 * </ol>
 * Redis 出故障时降级为只靠唯一索引，不影响提单。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IdempotencyGuard {
    static final String PENDING = "PENDING";
    private final StringRedisTemplate redis;

    public sealed interface Acquire permits Acquired, Processing, Done, Degraded {
    }

    /** 拿到处理权，继续执行业务。 */
    public record Acquired() implements Acquire {
    }

    /** 第一个请求还在处理中。 */
    public record Processing() implements Acquire {
    }

    /** 已经处理完，返回之前的结果 id。 */
    public record Done(long resultId) implements Acquire {
    }

    /** Redis 不可用，降级：只靠数据库唯一索引。 */
    public record Degraded() implements Acquire {
    }

    public Acquire tryAcquire(String key, Duration ttl) {
        try {
            Boolean ok = redis.opsForValue().setIfAbsent(key, PENDING, ttl);
            if (Boolean.TRUE.equals(ok)) {
                return new Acquired();
            }
            String v = redis.opsForValue().get(key);
            if (v == null) { // 刚好过期：再抢一次
                return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, PENDING, ttl)) ? new Acquired() : new Processing();
            }
            return PENDING.equals(v) ? new Processing() : new Done(Long.parseLong(v));
        } catch (DataAccessException e) {
            log.warn("Redis 不可用，幂等降级为数据库唯一索引: {}", e.getMessage());
            return new Degraded();
        }
    }

    public void markDone(String key, long resultId, Duration ttl) {
        safe(() -> redis.opsForValue().set(key, String.valueOf(resultId), ttl));
    }

    /** 业务失败时释放，允许用户用同一个 requestId 重试。 */
    public void release(String key) {
        safe(() -> redis.delete(key));
    }

    public Optional<String> peek(String key) {
        try {
            return Optional.ofNullable(redis.opsForValue().get(key));
        } catch (DataAccessException e) {
            return Optional.empty();
        }
    }

    private void safe(Runnable r) {
        try {
            r.run();
        } catch (DataAccessException e) {
            log.warn("Redis 操作失败: {}", e.getMessage());
        }
    }
}
