package com.example.ticket.sse;

import com.example.ticket.security.LoginUser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 本实例上的 SSE 连接。每个浏览器标签页一个 SseEmitter。
 * 多实例部署时，用户可能连在 A 实例上，而事件发生在 B 实例，所以事件先经 Redis Pub/Sub 广播（见 SsePublisher），
 * 每个实例只负责推给连在自己身上的连接。
 */
@Slf4j
@Component
public class SseHub implements SmartLifecycle {
    private record Conn(LoginUser user, SseEmitter emitter) {
    }

    private final Map<String, Conn> conns = new ConcurrentHashMap<>();
    private final AtomicLong seq = new AtomicLong();

    public SseEmitter register(LoginUser user) {
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L); // 30 分钟后由浏览器 EventSource 自动重连
        String id = user.id() + ":" + seq.incrementAndGet();
        conns.put(id, new Conn(user, emitter));
        emitter.onCompletion(() -> conns.remove(id));
        emitter.onTimeout(() -> conns.remove(id));
        emitter.onError(e -> conns.remove(id));
        send(id, emitter, "connected", Map.of("userId", user.id()));
        return emitter;
    }

    public void dispatch(SseMessage m) {
        conns.forEach((id, c) -> {
            boolean staff = c.user().role() != com.example.ticket.user.Role.EMPLOYEE;
            if ((m.toStaff() && staff) || (m.toUserIds() != null && m.toUserIds().contains(c.user().id()))) {
                send(id, c.emitter(), m.event(), m.data());
            }
        });
    }

    /** 心跳：每 15 秒发一条注释，防止 Nginx / 负载均衡因为连接空闲而断开。 */
    @Scheduled(fixedRate = 15000)
    public void heartbeat() {
        conns.forEach((id, c) -> {
            try {
                c.emitter().send(SseEmitter.event().comment("ping"));
            } catch (IOException | IllegalStateException e) {
                conns.remove(id);
            }
        });
    }

    public int size() {
        return conns.size();
    }

    // ---- 生命周期：停机时先主动关闭所有 SSE 连接 ----
    // SSE 是长连接，Tomcat 优雅停机会一直等它结束（默认最多 30 秒），发版时每个实例都要多等 30 秒。
    // 这里的 phase 比 Web 服务器的优雅停机大，所以会先被调用：关掉连接后浏览器 EventSource 自动重连到其他实例。
    private volatile boolean running;

    @Override
    public void start() {
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        conns.values().forEach(c -> c.emitter().complete());
        conns.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }

    private void send(String id, SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data));
        } catch (IOException | IllegalStateException e) {
            conns.remove(id); // 浏览器已经断开
        }
    }
}
