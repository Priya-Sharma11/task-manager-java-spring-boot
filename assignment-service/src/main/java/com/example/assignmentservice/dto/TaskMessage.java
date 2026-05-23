package com.example.assignmentservice.dto;

import java.time.Instant;
import java.util.List;

public class TaskMessage {

    private String id;
    private String description;
    private List<String> requiredSkills;
    private int priority;
    private Instant deadline;

    public TaskMessage() {}

    public String getId() {
        return id;
    }

    public TaskMessage setId(String id) {
        this.id = id;
        return this;
    }

    public String getDescription() {
        return description;
    }

    public TaskMessage setDescription(String description) {
        this.description = description;
        return this;
    }

    public List<String> getRequiredSkills() {
        return requiredSkills;
    }

    public TaskMessage setRequiredSkills(List<String> requiredSkills) {
        this.requiredSkills = requiredSkills;
        return this;
    }

    public int getPriority() {
        return priority;
    }

    public TaskMessage setPriority(int priority) {
        this.priority = priority;
        return this;
    }

    public Instant getDeadline() {
        return deadline;
    }

    public TaskMessage setDeadline(Instant deadline) {
        this.deadline = deadline;
        return this;
    }
}
