package com.example.ticket.cache;

import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 工单详情的旁路缓存（Cache Aside）。
 *
 * <p>读：先读缓存，未命中读库并回填；库里不存在也缓存一个空标记 60 秒，防止缓存穿透；
 * TTL 加随机抖动，防止大量 key 同时过期（缓存雪崩）。
 *
 * <p>写：先写库，<b>事务提交后</b>再删缓存；开启双删时，再延迟一段时间删第二次。
 * 为什么是"删"而不是"更新"缓存：两个写请求并发时，更新缓存的顺序可能和写库顺序相反，删除则没有这个问题。
 * 为什么要延迟双删：先写后删仍有一个窗口——读请求在写库前读到旧值、在删缓存后才回填，
 * 第二次删除把这个旧值清掉；延迟时间要大于一次"读库 + 回填"的耗时。
 * 两种顺序与双删的对比实验见 CacheConsistencyExperimentTest。
 */
@Slf4j
@Service
public class TicketCacheService {
    static final String NULL_MARKER = "__NULL__";
    private final StringRedisTemplate redis;
    private final TicketMapper ticketMapper;
    private final ObjectMapper json;
    private final boolean doubleDelete;
    private final long secondDeleteDelayMs;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "cache-double-delete");
        t.setDaemon(true);
        return t;
    });

    public TicketCacheService(StringRedisTemplate redis, TicketMapper ticketMapper, ObjectMapper json,
                              @Value("${app.cache.double-delete:true}") boolean doubleDelete,
                              @Value("${app.cache.second-delete-delay-ms:500}") long secondDeleteDelayMs) {
        this.redis = redis;
        this.ticketMapper = ticketMapper;
        this.json = json;
        this.doubleDelete = doubleDelete;
        this.secondDeleteDelayMs = secondDeleteDelayMs;
    }

    public static String key(Long id) {
        return "ticket:detail:" + id;
    }

    public Ticket get(Long id) {
        String cached = null;
        try {
            cached = redis.opsForValue().get(key(id));
        } catch (Exception e) {
            log.warn("读缓存失败，直接读库: {}", e.getMessage()); // 缓存故障不影响读
        }
        if (NULL_MARKER.equals(cached)) {
            return null;
        }
        if (cached != null) {
            try {
                return json.readValue(cached, Ticket.class);
            } catch (JsonProcessingException e) {
                log.warn("缓存反序列化失败 id={}", id);
            }
        }
        Ticket t = ticketMapper.selectById(id);
        try {
            if (t == null) {
                redis.opsForValue().set(key(id), NULL_MARKER, Duration.ofSeconds(60));
            } else {
                long ttl = 1800 + ThreadLocalRandom.current().nextLong(300);
                redis.opsForValue().set(key(id), json.writeValueAsString(t), Duration.ofSeconds(ttl));
            }
        } catch (Exception e) {
            log.warn("回填缓存失败 id={}: {}", id, e.getMessage());
        }
        return t;
    }

    /** 写库之后调用：有事务就等提交后再删，否则立刻删。 */
    public void evictAfterWrite(Long id) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictNow(id);
                }
            });
        } else {
            evictNow(id);
        }
    }

    private void evictNow(Long id) {
        delete(id);
        if (doubleDelete) {
            scheduler.schedule(() -> delete(id), secondDeleteDelayMs, TimeUnit.MILLISECONDS);
        }
    }

    private void delete(Long id) {
        try {
            redis.delete(key(id));
        } catch (Exception e) {
            // 删除失败会留下脏缓存，靠 TTL 兜底；生产可以把失败的 key 投递到 MQ 重试
            log.error("删除缓存失败 id={}", id, e);
        }
    }
}
