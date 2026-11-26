package com.example.ticket.oplog;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标在 Controller 方法上，自动记录"谁、什么时候、对哪张工单、做了什么、成没成功"。
 * ticketId 是 SpEL：可以引用方法参数（#id）或返回值（#result.data.id）。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OpLog {
    String action();

    String ticketId() default "";
}
