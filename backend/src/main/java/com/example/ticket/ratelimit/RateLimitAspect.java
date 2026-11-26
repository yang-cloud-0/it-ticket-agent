package com.example.ticket.ratelimit;

import com.example.ticket.common.BizException;
import com.example.ticket.common.ErrorCode;
import com.example.ticket.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Aspect
@Component
@Order(0) // 先于操作日志切面执行：被限流的请求也会记一条失败日志
@RequiredArgsConstructor
public class RateLimitAspect {
    private final RedisRateLimiter limiter;
    private final Environment env;

    @Before("@annotation(rateLimit)")
    public void check(RateLimit rateLimit) {
        int limit = Integer.parseInt(env.resolvePlaceholders(rateLimit.limit()));
        String key = "rl:" + rateLimit.key() + ":" + CurrentUser.get().id();
        if (!limiter.tryAcquire(key, limit, rateLimit.windowSeconds() * 1000L)) {
            throw new BizException(ErrorCode.TOO_MANY_REQUESTS,
                    "操作太频繁：每 " + rateLimit.windowSeconds() + " 秒最多 " + limit + " 次");
        }
    }
}
