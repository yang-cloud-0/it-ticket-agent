package com.example.ticket.ticket;

public record TicketChangedEvent(Long ticketId, String action) {
}
