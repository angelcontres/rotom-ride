package com.carbook.rides.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * RabbitMQ event publisher using persistent messages (delivery_mode = 2) and Publisher Confirms.
 */
@Component
public class RabbitEventPublisher implements EventPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final String exchange;
    private final long confirmTimeoutMs;

    public RabbitEventPublisher(
            RabbitTemplate rabbitTemplate,
            ObjectMapper objectMapper,
            @Value("${carbook.rabbitmq.exchange:carpool.events}") String exchange,
            @Value("${carbook.outbox.confirm-timeout-ms:5000}") long confirmTimeoutMs
    ) {
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
        this.exchange = exchange;
        this.confirmTimeoutMs = confirmTimeoutMs;
    }

    @Override
    public void publish(String routingKey, UUID eventId, Object envelope) {
        byte[] jsonBytes;
        try {
            jsonBytes = objectMapper.writeValueAsBytes(envelope);
        } catch (JsonProcessingException ex) {
            throw new PublishFailedException("Failed to serialize event envelope " + eventId, ex);
        }

        MessageProperties props = new MessageProperties();
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setContentEncoding(StandardCharsets.UTF_8.name());
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        props.setMessageId(eventId.toString());

        Message message = new Message(jsonBytes, props);
        CorrelationData correlationData = new CorrelationData(eventId.toString());

        try {
            rabbitTemplate.send(exchange, routingKey, message, correlationData);
            CorrelationData.Confirm confirm = correlationData.getFuture()
                    .get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
            if (confirm == null || !confirm.isAck()) {
                String reason = confirm == null ? "null confirm" : confirm.getReason();
                throw new PublishFailedException(
                        "RabbitMQ NACK for eventId=" + eventId + ": " + reason
                );
            }
        } catch (AmqpException | InterruptedException | ExecutionException | TimeoutException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new PublishFailedException("Failed to publish eventId=" + eventId + " to " + exchange, ex);
        }
    }
}
