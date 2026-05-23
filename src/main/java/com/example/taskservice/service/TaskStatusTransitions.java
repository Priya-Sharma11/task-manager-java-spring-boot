package com.example.taskservice.service;

import com.example.taskservice.entity.TaskStatus;

public final class TaskStatusTransitions {

    private TaskStatusTransitions() {}

    public static boolean isAllowed(TaskStatus from, TaskStatus to) {
        if (from == to) {
            return true;
        }
        return switch (from) {
            case PENDING -> to == TaskStatus.CANCELLED;
            case ASSIGNED -> to == TaskStatus.IN_PROGRESS
                    || to == TaskStatus.BLOCKED
                    || to == TaskStatus.DONE
                    || to == TaskStatus.CANCELLED;
            case IN_PROGRESS -> to == TaskStatus.BLOCKED
                    || to == TaskStatus.DONE
                    || to == TaskStatus.CANCELLED;
            case BLOCKED -> to == TaskStatus.IN_PROGRESS
                    || to == TaskStatus.DONE
                    || to == TaskStatus.CANCELLED;
            case DONE, CANCELLED -> false;
        };
    }
}
