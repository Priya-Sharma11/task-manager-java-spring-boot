package com.example.taskservice.service;

import com.example.taskservice.dto.TaskStatusUpdateRequest;
import com.example.taskservice.entity.Task;

import java.util.List;
import java.util.Optional;

public interface TaskService {

    Task createTask(Task task);

    Task enqueueForAssignment(String taskId);

    List<Task> getAllTasks();

    Optional<Task> getTaskById(String id);

    Task updateStatus(String taskId, TaskStatusUpdateRequest request);
}
