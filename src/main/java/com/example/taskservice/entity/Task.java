package com.example.taskservice.entity;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Document(collection = "tasks")
public class Task {

    @Id
    private String id;
    private String description;
    private List<String> requiredSkills;
    private TaskStatus status;
    private String assignedEmployeeId;
    private String assignedEmployeeName;
    private int priority;
    private Instant deadline;

    @CreatedDate
    private Instant createdDate;
    @LastModifiedDate
    private Instant updateDate;

    public Task() {}

    public Task(String description, List<String> requiredSkills, int priority) {
        this.description = description;
        this.requiredSkills = requiredSkills;
        this.priority = priority;
        this.status = TaskStatus.PENDING;
    }

    public String getId() {
        return id;
    }

    public Task setId(String id) {
        this.id = id;
        return this;
    }

    public String getDescription() {
        return description;
    }

    public Task setDescription(String description) {
        this.description = description;
        return this;
    }

    public List<String> getRequiredSkills() {
        return requiredSkills;
    }

    public Task setRequiredSkills(List<String> requiredSkills) {
        this.requiredSkills = requiredSkills;
        return this;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public Task setStatus(TaskStatus status) {
        this.status = status;
        return this;
    }

    public String getAssignedEmployeeId() {
        return assignedEmployeeId;
    }

    public Task setAssignedEmployeeId(String assignedEmployeeId) {
        this.assignedEmployeeId = assignedEmployeeId;
        return this;
    }

    public String getAssignedEmployeeName() {
        return assignedEmployeeName;
    }

    public Task setAssignedEmployeeName(String assignedEmployeeName) {
        this.assignedEmployeeName = assignedEmployeeName;
        return this;
    }

    public int getPriority() {
        return priority;
    }

    public Task setPriority(int priority) {
        this.priority = priority;
        return this;
    }

    public Instant getDeadline() {
        return deadline;
    }

    public Task setDeadline(Instant deadline) {
        this.deadline = deadline;
        return this;
    }

    public Instant getCreatedDate() {
        return createdDate;
    }

    public Task setCreatedDate(Instant createdDate) {
        this.createdDate = createdDate;
        return this;
    }

    public Instant getUpdateDate() {
        return updateDate;
    }

    public Task setUpdateDate(Instant updateDate) {
        this.updateDate = updateDate;
        return this;
    }
}
