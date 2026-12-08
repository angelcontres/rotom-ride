package com.carbook.rides.messaging;

import com.carbook.rides.service.ContributionResultHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Manual-ACK RabbitMQ consumer for rides.contribution-results.q.
 * Invalid/malformed messages are NACKed without requeue so RabbitMQ routes them to carpool.dlx / DLQ.
 */
@Component
public class ContributionResultsListener {

    private static final Logger log = LoggerFactory.getLogger(ContributionResultsListener.class);

    private final ObjectMapper objectMapper;
    private final ContributionResultHandler handler;

    public ContributionResultsListener(ObjectMapper objectMapper, ContributionResultHandler handler) {
        this.objectMapper = objectMapper;
        this.handler = handler;
    }

    @RabbitListener(queues = "rides.contribution-results.q", ackMode = "MANUAL")
    public void onMessage(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        try {
            EventEnvelope envelope = objectMapper.readValue(message.getBody(), EventEnvelope.class);
            handler.handleEvent(envelope);
            channel.basicAck(deliveryTag, false);
        } catch (IllegalArgumentException | IOException ex) {
            log.error("Invalid contribution result message routed to DLQ: {}", ex.getMessage());
            channel.basicNack(deliveryTag, false, false);
        } catch (RuntimeException ex) {
            log.error("Processing failure on rides.contribution-results.q; NACK without requeue", ex);
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
