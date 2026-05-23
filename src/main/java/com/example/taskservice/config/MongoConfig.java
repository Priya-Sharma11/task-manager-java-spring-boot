package com.example.taskservice.config;

import com.example.taskservice.entity.TaskStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;

import java.util.Arrays;
import java.util.Locale;

@Configuration
public class MongoConfig {

    @Bean
    public MongoCustomConversions mongoCustomConversions() {
        return new MongoCustomConversions(Arrays.asList(
                new StringToTaskStatusConverter(),
                new TaskStatusToStringConverter()
        ));
    }

    @ReadingConverter
    static class StringToTaskStatusConverter implements Converter<String, TaskStatus> {

        @Override
        public TaskStatus convert(String source) {
            if (source == null || source.isBlank()) {
                return null;
            }
            String s = source.trim();
            try {
                return TaskStatus.valueOf(s);
            } catch (IllegalArgumentException ignored) {
                return switch (s.toLowerCase(Locale.ROOT)) {
                    case "completed", "complete", "closed" -> TaskStatus.DONE;
                    case "pending" -> TaskStatus.PENDING;
                    case "assigned" -> TaskStatus.ASSIGNED;
                    case "in_progress", "in progress", "inprogress" -> TaskStatus.IN_PROGRESS;
                    case "blocked" -> TaskStatus.BLOCKED;
                    case "cancelled", "canceled" -> TaskStatus.CANCELLED;
                    default -> throw new IllegalStateException("Unknown task status in database: " + source);
                };
            }
        }
    }

    @WritingConverter
    static class TaskStatusToStringConverter implements Converter<TaskStatus, String> {

        @Override
        public String convert(TaskStatus source) {
            return source == null ? null : source.name();
        }
    }
}
