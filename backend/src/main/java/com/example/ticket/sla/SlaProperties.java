package com.example.ticket.sla;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "app.sla")
public record SlaProperties(Duration P1, Duration P2, Duration P3, Duration P4) {
    public Duration of(String priority) {
        return switch (priority) {
            case "P1" -> P1;
            case "P2" -> P2;
            case "P4" -> P4;
            default -> P3;
        };
    }

    public static String raise(String priority) {
        return switch (priority) {
            case "P4" -> "P3";
            case "P3" -> "P2";
            default -> "P1";
        };
    }
}
