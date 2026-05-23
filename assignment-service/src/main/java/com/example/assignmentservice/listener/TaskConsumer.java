package com.example.assignmentservice.listener;

import com.example.assignmentservice.dto.TaskMessage;
import com.example.assignmentservice.service.AssignmentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class TaskConsumer {

    private static final Logger log = LoggerFactory.getLogger(TaskConsumer.class);

    @Autowired
    private AssignmentService assignmentService;

    @RabbitListener(queues = "task-queue")
    public void receiveTask(TaskMessage task) {
        if (task == null || task.getId() == null) {
            log.warn("Received null or empty task; ignoring");
            return;
        }

        log.info("[RabbitMQ] Message received for taskId={} description={} priority={} skills={}",
                task.getId(), task.getDescription(), task.getPriority(), task.getRequiredSkills());

        Thread.startVirtualThread(() -> {
            try {
                log.info("[TaskConsumer] Starting assignment in virtual thread for taskId={}", task.getId());
                assignmentService.assignTask(task);
                log.info("[TaskConsumer] Finished assignment for taskId={} (see ASSIGNMENT COMPLETE log above)", task.getId());
            } catch (Exception e) {
                log.error("[TaskConsumer] FAILED assignment for taskId={}: {}", task.getId(), e.getMessage(), e);
            }
        });
    }
}
