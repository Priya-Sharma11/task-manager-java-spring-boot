package com.example.assignmentservice.config;

import com.example.assignmentservice.dto.TaskMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.MessageConversionException;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    @Value("${task.queue}")
    private String taskQueueName;

    @Bean
    public Queue taskQueue() {
        return new Queue(taskQueueName, true);
    }
    @Bean
    public MessageConverter jsonMessageConverter() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return new MessageConverter() {
            @Override
            public Object fromMessage(Message message) {
                try {
                    return objectMapper.readValue(message.getBody(), TaskMessage.class);
                } catch (Exception e) {
                    throw new MessageConversionException("Failed to convert to TaskMessage", e);
                }
            }

            @Override
            public Message toMessage(Object object, MessageProperties messageProperties) {
                throw new UnsupportedOperationException("Assignment service only consumes");
            }
        };
    }
}
