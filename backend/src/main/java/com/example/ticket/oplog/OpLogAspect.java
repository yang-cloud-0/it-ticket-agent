package com.example.ticket.oplog;

import com.example.ticket.security.LoginUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * 操作日志切面。
 * 标在 Controller 上而不是 Service 上：Controller 在事务外，业务失败回滚时，"失败"这条日志仍然能写进去。
 * 写日志本身失败只记 warn，不影响业务结果。
 */
@Slf4j
@Aspect
@Component
@org.springframework.core.annotation.Order(1)
@RequiredArgsConstructor
public class OpLogAspect {
    private final OpLogMapper mapper;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final DefaultParameterNameDiscoverer names = new DefaultParameterNameDiscoverer();

    @Around("@annotation(opLog)")
    public Object around(ProceedingJoinPoint pjp, OpLog opLog) throws Throwable {
        long start = System.currentTimeMillis();
        LoginUser user = currentUser();
        try {
            Object result = pjp.proceed();
            save(opLog, pjp, result, user, true, null, start);
            return result;
        } catch (Throwable e) {
            save(opLog, pjp, null, user, false, e.getMessage(), start);
            throw e;
        }
    }

    private void save(OpLog opLog, ProceedingJoinPoint pjp, Object result, LoginUser user,
                      boolean ok, String message, long start) {
        try {
            OpLogRecord r = new OpLogRecord();
            r.setAction(opLog.action());
            r.setTicketId(resolveTicketId(opLog, pjp, result));
            r.setSuccess(ok);
            r.setMessage(message == null ? null : message.substring(0, Math.min(500, message.length())));
            r.setCostMs((int) (System.currentTimeMillis() - start));
            if (user != null) {
                r.setUserId(user.id());
                r.setUsername(user.username());
            }
            mapper.insert(r);
        } catch (Exception e) {
            log.warn("写操作日志失败 action={}", opLog.action(), e);
        }
    }

    private Long resolveTicketId(OpLog opLog, ProceedingJoinPoint pjp, Object result) {
        if (opLog.ticketId().isBlank()) {
            return null;
        }
        MethodSignature sig = (MethodSignature) pjp.getSignature();
        var ctx = new MethodBasedEvaluationContext(null, sig.getMethod(), pjp.getArgs(), names);
        ctx.setVariable("result", result);
        try {
            Object v = parser.parseExpression(opLog.ticketId()).getValue(ctx);
            return v == null ? null : Long.valueOf(v.toString());
        } catch (Exception e) {
            return null; // 失败时 #result 为 null，取不到 id 属于正常情况
        }
    }

    private LoginUser currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof LoginUser u ? u : null;
    }
}
