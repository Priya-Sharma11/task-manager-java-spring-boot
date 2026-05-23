package com.example.taskservice.dto;

import com.example.taskservice.entity.TaskStatus;


public class TaskStatusUpdateRequest {

    private TaskStatus status;

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(TaskStatus status) {
        this.status = status;
    }
}
