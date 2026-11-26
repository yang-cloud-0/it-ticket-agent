package com.example.ticket.ticket;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class TicketDtos {
    private TicketDtos() {
    }

    public record CreateTicketRequest(
            @NotBlank(message = "requestId 不能为空") @Size(max = 64, message = "requestId 最多 64 位") String requestId,
            @NotBlank(message = "标题不能为空") @Size(max = 100, message = "标题最多 100 字") String title,
            @NotBlank(message = "描述不能为空") @Size(max = 2000, message = "描述最多 2000 字") String content,
            @Pattern(regexp = "NETWORK|ACCOUNT|HARDWARE|SOFTWARE|OTHER", message = "分类不合法") String category,
            @Pattern(regexp = "P[1-4]", message = "优先级只能是 P1~P4") String priority) {
    }

    public record TicketQuery(TicketStatus status, String category, Long assigneeId, Integer page, Integer size) {
        public long pageOrDefault() {
            return page == null || page < 1 ? 1 : page;
        }

        public long sizeOrDefault() {
            return size == null || size < 1 ? 10 : size;
        }
    }
}
