package com.example.ticket.ai;

import java.math.BigDecimal;

public record ClassificationResult(String source, String category, String priority, Long assigneeId,
                                   BigDecimal confidence, String reason) {
}
