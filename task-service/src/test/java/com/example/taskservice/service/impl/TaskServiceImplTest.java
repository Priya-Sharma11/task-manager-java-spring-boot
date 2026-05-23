package com.example.taskservice.service.impl;

import com.example.taskservice.client.AssignmentHistoryClient;
import com.example.taskservice.dto.AssignmentHistoryEntry;
import com.example.taskservice.entity.Task;
import com.example.taskservice.entity.TaskStatus;
import com.example.taskservice.exception.TaskApiException;
import com.example.taskservice.repository.TaskRepository;
import com.example.taskservice.utils.MessageSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Queue;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskServiceImplTest {

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private MessageSender messageSender;

    @Mock
    private Queue taskQueue;

    @Mock
    private AssignmentHistoryClient assignmentHistoryClient;

    @InjectMocks
    private TaskServiceImpl taskService;

    @BeforeEach
    void fastPoll() {
        ReflectionTestUtils.setField(taskService, "assignmentWaitTimeoutMs", 10_000L);
        ReflectionTestUtils.setField(taskService, "assignmentPollIntervalMs", 1L);
    }

    @Test
    void enqueueForAssignment_updatesTaskWhenHistoryAppears() {
        Task pending = new Task();
        pending.setId("task-1");
        pending.setDescription("d");
        pending.setRequiredSkills(List.of("Java"));
        pending.setStatus(TaskStatus.PENDING);
        pending.setPriority(3);

        when(taskRepository.findById("task-1")).thenReturn(Optional.of(pending));

        AssignmentHistoryEntry latest = new AssignmentHistoryEntry();
        latest.setEmployeeId("emp-9");
        latest.setEmployeeName("Alex");

        AtomicInteger historyCalls = new AtomicInteger(0);
        when(assignmentHistoryClient.getHistoryForTask("task-1")).thenAnswer(inv -> {
            if (historyCalls.getAndIncrement() == 0) {
                return List.of();
            }
            if (historyCalls.get() < 3) {
                return List.of();
            }
            return List.of(latest);
        });

        Task saved = new Task();
        saved.setId("task-1");
        saved.setStatus(TaskStatus.ASSIGNED);
        saved.setAssignedEmployeeId("emp-9");
        saved.setAssignedEmployeeName("Alex");
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));

        Task result = taskService.enqueueForAssignment("task-1");

        assertThat(result.getStatus()).isEqualTo(TaskStatus.ASSIGNED);
        assertThat(result.getAssignedEmployeeId()).isEqualTo("emp-9");
        assertThat(result.getAssignedEmployeeName()).isEqualTo("Alex");
        verify(messageSender).sendMessageUsingDirectMessaging(eq(taskQueue), any());
    }

    @Test
    void enqueueForAssignment_timesOut_whenHistoryNeverGrows() {
        Task pending = new Task();
        pending.setId("task-1");
        pending.setRequiredSkills(List.of("Go"));
        pending.setStatus(TaskStatus.PENDING);

        when(taskRepository.findById("task-1")).thenReturn(Optional.of(pending));
        when(assignmentHistoryClient.getHistoryForTask("task-1")).thenReturn(List.of());

        ReflectionTestUtils.setField(taskService, "assignmentWaitTimeoutMs", 50L);
        ReflectionTestUtils.setField(taskService, "assignmentPollIntervalMs", 5L);

        assertThatThrownBy(() -> taskService.enqueueForAssignment("task-1"))
                .isInstanceOf(TaskApiException.class)
                .extracting(ex -> ((TaskApiException) ex).getHttpStatus())
                .isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
    }
}
