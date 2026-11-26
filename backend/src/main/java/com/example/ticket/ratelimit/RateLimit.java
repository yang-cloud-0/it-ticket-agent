package com.example.ticket.ratelimit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 按"接口 + 当前用户"限流。limit 支持 ${} 占位符，便于不同环境配置。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {
    String key();

    String limit();

    int windowSeconds() default 60;
}
