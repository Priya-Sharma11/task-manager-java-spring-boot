package com.example.taskservice.controller;

import com.example.taskservice.dto.TaskStatusUpdateRequest;
import com.example.taskservice.entity.Task;
import com.example.taskservice.service.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/tasks")
public class TaskController {

    private static final Logger log = LoggerFactory.getLogger(TaskController.class);

    @Autowired
    private TaskService taskService;

    @PostMapping
    public Task createTask(@RequestBody Task task) {
        log.info("[API] POST /tasks create task description={} skills={}", task.getDescription(), task.getRequiredSkills());
        return taskService.createTask(task);
    }

    //send msg to assignment queue to assign a task to employee
    @PostMapping("/{id}/request-assignment")
    public Task requestAssignment(@PathVariable("id") String id) {
        log.info("[API] POST /tasks/{}/request-assignment — queue + wait for assignment result", id);
        return taskService.enqueueForAssignment(id);
    }

    @GetMapping("/{id}")
    public Task getTask(@PathVariable("id") String id) {
        log.info("[API] GET /tasks/{}", id);
        return taskService.getTaskById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
    }

    @GetMapping
    public Iterable<Task> getAllTasks() {
        log.info("[API] GET /tasks (list all)");
        return taskService.getAllTasks();
    }

    @PatchMapping("/{id}/status")
    public Task updateStatus(@PathVariable("id") String id, @RequestBody TaskStatusUpdateRequest body) {
        log.info("[API] PATCH /tasks/{}/status -> {}", id, body != null ? body.getStatus() : null);
        return taskService.updateStatus(id, body);
    }
}
