package com.example.ticket.sla;

import com.example.ticket.mq.ReliableConsumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SlaConsumer {
    private final ReliableConsumer reliable;
    private final SlaService slaService;
    private final ObjectMapper json;

    @RabbitListener(queues = SlaMqConfig.Q_EXPIRED, containerFactory = "rawListenerFactory")
    public void onMessage(Message message) {
        reliable.consume(SlaMqConfig.Q_EXPIRED, message,
                () -> slaService.onExpired(json.readValue(message.getBody(), SlaMessage.class)));
    }
}
