package com.example.ticket.ticket;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ticket.common.PageResult;
import com.example.ticket.oplog.OpLog;
import com.example.ticket.oplog.OpLogMapper;
import com.example.ticket.oplog.OpLogRecord;
import com.example.ticket.ratelimit.RateLimit;
import com.example.ticket.common.Result;
import com.example.ticket.security.CurrentUser;
import com.example.ticket.ticket.TicketDtos.CreateTicketRequest;
import com.example.ticket.ticket.TicketDtos.TicketQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tickets")
@RequiredArgsConstructor
public class TicketController {
    private final TicketService ticketService;
    private final OpLogMapper opLogMapper;
    private final TicketAssignService assignService;

    @PostMapping
    @PreAuthorize("hasRole('EMPLOYEE')")
    @OpLog(action = "提交工单", ticketId = "#result.data.id")
    @RateLimit(key = "ticket:create", limit = "${app.rate-limit.create-per-minute:5}")
    public Result<Ticket> create(@Valid @RequestBody CreateTicketRequest req) {
        return Result.ok(ticketService.create(CurrentUser.get(), req));
    }

    @GetMapping
    public Result<PageResult<Ticket>> page(TicketQuery query) {
        return Result.ok(ticketService.page(CurrentUser.get(), query));
    }

    public record ChangeStatusRequest(@NotNull(message = "目标状态不能为空") TicketStatus target) {
    }

    @PatchMapping("/{id}/status")
    @OpLog(action = "变更状态", ticketId = "#id")
    public Result<Ticket> changeStatus(@PathVariable Long id, @Valid @RequestBody ChangeStatusRequest req) {
        return Result.ok(ticketService.changeStatus(CurrentUser.get(), id, req.target()));
    }

    @PostMapping("/{id}/claim")
    @PreAuthorize("hasRole('AGENT')")
    @OpLog(action = "抢单", ticketId = "#id")
    public Result<Ticket> claim(@PathVariable Long id) {
        return Result.ok(assignService.claim(CurrentUser.get(), id));
    }

    public record AssignRequest(@NotNull(message = "处理人不能为空") Long assigneeId) {
    }

    @PostMapping("/{id}/assign")
    @PreAuthorize("hasRole('ADMIN')")
    @OpLog(action = "指派", ticketId = "#id")
    public Result<Ticket> assign(@PathVariable Long id, @Valid @RequestBody AssignRequest req) {
        return Result.ok(assignService.adminAssign(id, req.assigneeId()));
    }

    @GetMapping("/stats")
    @PreAuthorize("hasAnyRole('AGENT','ADMIN')")
    public Result<Map<String, Object>> stats(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return Result.ok(ticketService.stats(from, to));
    }

    @GetMapping("/{id}/logs")
    public Result<List<OpLogRecord>> logs(@PathVariable Long id) {
        ticketService.detail(CurrentUser.get(), id); // 复用数据权限校验
        return Result.ok(opLogMapper.selectList(new LambdaQueryWrapper<OpLogRecord>()
                .eq(OpLogRecord::getTicketId, id).orderByAsc(OpLogRecord::getId)));
    }

    @GetMapping("/{id}")
    public Result<Ticket> detail(@PathVariable Long id) {
        return Result.ok(ticketService.detail(CurrentUser.get(), id));
    }
}
