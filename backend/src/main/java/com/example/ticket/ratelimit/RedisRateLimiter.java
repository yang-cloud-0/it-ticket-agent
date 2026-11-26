package com.example.ticket.ratelimit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Slf4j
@Component
public class RedisRateLimiter {
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> script;

    public RedisRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
        this.script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("lua/sliding_window.lua"));
        script.setResultType(Long.class);
    }

    /** @return true 放行；Redis 故障时放行（限流是保护手段，不能因为它挂了让业务不可用）。 */
    public boolean tryAcquire(String key, int limit, long windowMillis) {
        try {
            Long r = redis.execute(script, List.of(key), String.valueOf(System.currentTimeMillis()),
                    String.valueOf(windowMillis), String.valueOf(limit), UUID.randomUUID().toString());
            return r != null && r == 1L;
        } catch (Exception e) {
            log.warn("限流脚本执行失败，放行: {}", e.getMessage());
            return true;
        }
    }
}
