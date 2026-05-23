package com.example.taskservice.service;

import com.example.taskservice.entity.TaskStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskStatusTransitionsTest {

    @Test
    void pendingMayCancelOnly() {
        assertTrue(TaskStatusTransitions.isAllowed(TaskStatus.PENDING, TaskStatus.CANCELLED));
        assertFalse(TaskStatusTransitions.isAllowed(TaskStatus.PENDING, TaskStatus.IN_PROGRESS));
        assertFalse(TaskStatusTransitions.isAllowed(TaskStatus.PENDING, TaskStatus.ASSIGNED));
    }

    @Test
    void assignedMayProgressOrFinish() {
        assertTrue(TaskStatusTransitions.isAllowed(TaskStatus.ASSIGNED, TaskStatus.IN_PROGRESS));
        assertTrue(TaskStatusTransitions.isAllowed(TaskStatus.ASSIGNED, TaskStatus.DONE));
        assertFalse(TaskStatusTransitions.isAllowed(TaskStatus.ASSIGNED, TaskStatus.PENDING));
    }

    @Test
    void terminalStatesImmutable() {
        assertFalse(TaskStatusTransitions.isAllowed(TaskStatus.DONE, TaskStatus.IN_PROGRESS));
        assertFalse(TaskStatusTransitions.isAllowed(TaskStatus.CANCELLED, TaskStatus.ASSIGNED));
    }
}
