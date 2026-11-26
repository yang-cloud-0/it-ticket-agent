package com.example.ticket.ticket;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ticket")
public class Ticket {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String requestId;
    private String title;
    private String content;
    private String category;
    private String priority;
    private TicketStatus status;
    private Long creatorId;
    private Long assigneeId;
    /** 乐观锁：updateById 时自动带上 WHERE version = ? 并把 version + 1。 */
    @Version
    private Integer version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime resolvedAt;
    private LocalDateTime slaDeadline;
    private Integer escalateCount;
    private String aiStatus;
    private String aiSource;
    private String aiCategory;
    private String aiPriority;
    private Long aiAssigneeId;
    private java.math.BigDecimal aiConfidence;
    private String aiReason;
}
