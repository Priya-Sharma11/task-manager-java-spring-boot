package com.example.taskservice.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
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
            public Message toMessage(Object object, MessageProperties messageProperties) {
                try {
                    byte[] bytes = objectMapper.writeValueAsBytes(object);
                    messageProperties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
                    return new Message(bytes, messageProperties);
                } catch (Exception e) {
                    throw new org.springframework.amqp.support.converter.MessageConversionException(
                            "Failed to convert to JSON", e);
                }
            }

            @Override
            public Object fromMessage(Message message) {
                throw new UnsupportedOperationException("Task service only publishes");
            }
        };
    }
}
