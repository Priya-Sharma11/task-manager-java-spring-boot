package com.example.taskservice.utils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class MessageSender {

    private static final Logger log = LoggerFactory.getLogger(MessageSender.class);

    @Autowired
    private RabbitTemplate rabbitTemplate;

    public void sendMessageUsingDirectMessaging(Queue queue, Object data) {
        log.info("Sending message to queue {}: {}", queue.getName(), data);
        try {
            rabbitTemplate.convertAndSend(queue.getName(), data);
            log.info("Message sent to queue {}", queue.getName());
        } catch (AmqpException e) {
            log.error("Error sending message to queue {}: {}", queue.getName(), e.getMessage());
            throw e;
        }
    }
}
