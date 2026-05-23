package com.example.taskservice.service.impl;

import com.example.taskservice.client.AssignmentHistoryClient;
import com.example.taskservice.dto.AssignmentHistoryEntry;
import com.example.taskservice.dto.TaskMessage;
import com.example.taskservice.dto.TaskStatusUpdateRequest;
import com.example.taskservice.entity.Task;
import com.example.taskservice.entity.TaskStatus;
import com.example.taskservice.repository.TaskRepository;
import com.example.taskservice.exception.TaskApiException;
import com.example.taskservice.service.TaskService;
import com.example.taskservice.service.TaskStatusTransitions;
import com.example.taskservice.utils.MessageSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class TaskServiceImpl implements TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskServiceImpl.class);

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private MessageSender messageSender;

    @Autowired
    @Qualifier("taskQueue")
    private Queue taskQueue;

    @Autowired
    private AssignmentHistoryClient assignmentHistoryClient;

    @Value("${assignment.wait.timeout-ms:30000}")
    private long assignmentWaitTimeoutMs;

    @Value("${assignment.wait.poll-interval-ms:150}")
    private long assignmentPollIntervalMs;

    @Override
    public Task createTask(Task task) {

        task.setStatus(TaskStatus.PENDING);

        Task savedTask = taskRepository.save(task);

        log.info("Task saved to DB (not queued yet): id={}, description={}, status={}, priority={}, deadline={}, requiredSkills={}",
                savedTask.getId(), savedTask.getDescription(), savedTask.getStatus(),
                savedTask.getPriority(), savedTask.getDeadline(), savedTask.getRequiredSkills());

        return savedTask;
    }

    @Override
    public Task enqueueForAssignment(String taskId) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskApiException("Task not found: " + taskId));

        if (task.getStatus() != TaskStatus.PENDING) {
            throw new TaskApiException(
                    "Only PENDING tasks can be queued for assignment; current status is " + task.getStatus());
        }
        if (task.getRequiredSkills() == null || task.getRequiredSkills().isEmpty()) {
            throw new TaskApiException("Task has no required skills; cannot assign");
        }

        int historyCountBefore = assignmentHistoryClient.getHistoryForTask(taskId).size();

        TaskMessage message = new TaskMessage();
        message.setId(task.getId());
        message.setDescription(task.getDescription());
        message.setRequiredSkills(task.getRequiredSkills());
        message.setPriority(task.getPriority());
        message.setDeadline(task.getDeadline());

        log.info("Sending task {} to assignment queue (history rows before={})", taskId, historyCountBefore);
        messageSender.sendMessageUsingDirectMessaging(taskQueue, message);

        long deadlineMs = System.currentTimeMillis() + assignmentWaitTimeoutMs;
        while (System.currentTimeMillis() < deadlineMs) {
            try {
                Thread.sleep(assignmentPollIntervalMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new TaskApiException("Interrupted while waiting for assignment");
            }
            List<AssignmentHistoryEntry> history = assignmentHistoryClient.getHistoryForTask(taskId);
            if (history.size() > historyCountBefore) {
                AssignmentHistoryEntry latest = history.get(0);
                task.setAssignedEmployeeId(latest.getEmployeeId());
                task.setAssignedEmployeeName(latest.getEmployeeName());
                task.setStatus(TaskStatus.ASSIGNED);
                Task updated = taskRepository.save(task);
                log.info("Task {} assigned to {} ({}) — persisted on task document",
                        taskId, latest.getEmployeeName(), latest.getEmployeeId());
                return updated;
            }
        }

        throw new TaskApiException(
                "Assignment did not complete within " + (assignmentWaitTimeoutMs / 1000)
                        + "s. Check assignment-service and employee-service are running and skills match a candidate.",
                HttpStatus.GATEWAY_TIMEOUT);
    }

    @Override
    public List<Task> getAllTasks() {
        List<Task> all = taskRepository.findAll();
        log.info("[TASK] listAll: returning {} task(s)", all.size());
        return all;
    }

    @Override
    public Optional<Task> getTaskById(String id) {
        return taskRepository.findById(id);
    }

    @Override
    public Task updateStatus(String taskId, TaskStatusUpdateRequest request) {
        if (request == null || request.getStatus() == null) {
            throw new TaskApiException("status is required");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskApiException("Task not found: " + taskId));

        TaskStatus current = task.getStatus();
        TaskStatus next = request.getStatus();

        if (next == TaskStatus.ASSIGNED) {
            throw new TaskApiException("ASSIGNED is set only by assignment flow (see assignment_history), not via this API");
        }

        if (!TaskStatusTransitions.isAllowed(current, next)) {
            throw new TaskApiException("Invalid status transition: " + current + " -> " + next);
        }

        task.setStatus(next);
        Task updated = taskRepository.save(task);
        log.info("Task {} status {} -> {}", taskId, current, next);
        return updated;
    }
}
