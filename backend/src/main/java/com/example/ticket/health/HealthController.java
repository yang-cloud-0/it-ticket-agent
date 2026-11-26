package com.example.ticket.health;

import com.example.ticket.common.Result;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {
    private final JdbcTemplate jdbc;

    public HealthController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 顺带检查数据库连通性，容器编排时用它做健康检查。 */
    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        Integer one = jdbc.queryForObject("SELECT 1", Integer.class);
        return Result.ok(Map.of("db", one != null && one == 1 ? "up" : "down"));
    }
}
