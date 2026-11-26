package com.example.ticket.ticket;

import com.example.ticket.common.PageResult;
import com.example.ticket.common.Result;
import com.example.ticket.security.CurrentUser;
import com.example.ticket.ticket.TicketDtos.CreateTicketRequest;
import com.example.ticket.ticket.TicketDtos.TicketQuery;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tickets")
@RequiredArgsConstructor
public class TicketController {
    private final TicketService ticketService;

    @PostMapping
    @PreAuthorize("hasRole('EMPLOYEE')")
    public Result<Ticket> create(@Valid @RequestBody CreateTicketRequest req) {
        return Result.ok(ticketService.create(CurrentUser.get(), req));
    }

    @GetMapping
    public Result<PageResult<Ticket>> page(TicketQuery query) {
        return Result.ok(ticketService.page(CurrentUser.get(), query));
    }

    @GetMapping("/{id}")
    public Result<Ticket> detail(@PathVariable Long id) {
        return Result.ok(ticketService.detail(CurrentUser.get(), id));
    }
}
