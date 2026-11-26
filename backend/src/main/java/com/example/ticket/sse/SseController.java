package com.example.ticket.sse;

import com.example.ticket.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.servlet.http.HttpServletResponse;

@RestController
@RequiredArgsConstructor
public class SseController {
    private final SseHub hub;

    /** 浏览器用 new EventSource('/api/sse/subscribe?token=...') 订阅。 */
    @GetMapping(value = "/api/sse/subscribe", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribe(HttpServletResponse resp) {
        resp.setHeader("X-Accel-Buffering", "no"); // 经过 Nginx 时关闭缓冲，否则事件会攒一批才到浏览器
        resp.setHeader("Cache-Control", "no-cache");
        return hub.register(CurrentUser.get());
    }
}
