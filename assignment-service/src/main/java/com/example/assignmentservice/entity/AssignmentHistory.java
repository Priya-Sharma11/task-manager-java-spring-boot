package com.example.assignmentservice.entity;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document(collection = "assignment_history")
public class AssignmentHistory {

    @Id
    private String id;
    private String taskId;
    private String employeeId;
    private String employeeName;
    private double skillMatch;
    private int workload;
    private int priority;

    @CreatedDate
    private Instant createdDate;
    @LastModifiedDate
    private Instant updateDate;

    public AssignmentHistory() {

    }

    public String getId() {
        return id;
    }

    public AssignmentHistory setId(String id) {
        this.id = id;
        return this;
    }

    public String getTaskId() {
        return taskId;
    }

    public AssignmentHistory setTaskId(String taskId) {
        this.taskId = taskId;
        return this;
    }

    public String getEmployeeId() {
        return employeeId;
    }

    public AssignmentHistory setEmployeeId(String employeeId) {
        this.employeeId = employeeId;
        return this;
    }

    public String getEmployeeName() {
        return employeeName;
    }

    public AssignmentHistory setEmployeeName(String employeeName) {
        this.employeeName = employeeName;
        return this;
    }

    public double getSkillMatch() {
        return skillMatch;
    }

    public AssignmentHistory setSkillMatch(double skillMatch) {
        this.skillMatch = skillMatch;
        return this;
    }

    public int getWorkload() {
        return workload;
    }

    public AssignmentHistory setWorkload(int workload) {
        this.workload = workload;
        return this;
    }

    public int getPriority() {
        return priority;
    }

    public AssignmentHistory setPriority(int priority) {
        this.priority = priority;
        return this;
    }

    public Instant getCreatedDate() {
        return createdDate;
    }

    public AssignmentHistory setCreatedDate(Instant createdDate) {
        this.createdDate = createdDate;
        return this;
    }

    public Instant getUpdateDate() {
        return updateDate;
    }

    public AssignmentHistory setUpdateDate(Instant updateDate) {
        this.updateDate = updateDate;
        return this;
    }
}
