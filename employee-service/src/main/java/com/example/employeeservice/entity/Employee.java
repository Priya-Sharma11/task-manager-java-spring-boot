package com.example.employeeservice.entity;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Document(collection = "employees")
public class Employee {

    @Id
    private String id;

    private String name;

    private List<String> skills;

    private int currentWorkload;

    private double performanceScore;

    @CreatedDate
    private Instant createdDate;
    @LastModifiedDate
    private Instant updateDate;

    public Employee() {}

    public Employee(String name, List<String> skills, int currentWorkload, double performanceScore) {
        this.name = name;
        this.skills = skills;
        this.currentWorkload = currentWorkload;
        this.performanceScore = performanceScore;
    }

    public String getId() {
        return id;
    }

    public Employee setId(String id) {
        this.id = id;
        return this;
    }

    public String getName() {
        return name;
    }

    public Employee setName(String name) {
        this.name = name;
        return this;
    }

    public List<String> getSkills() {
        return skills;
    }

    public Employee setSkills(List<String> skills) {
        this.skills = skills;
        return this;
    }

    public int getCurrentWorkload() {
        return currentWorkload;
    }

    public Employee setCurrentWorkload(int currentWorkload) {
        this.currentWorkload = currentWorkload;
        return this;
    }

    public double getPerformanceScore() {
        return performanceScore;
    }

    public Employee setPerformanceScore(double performanceScore) {
        this.performanceScore = performanceScore;
        return this;
    }

    public Instant getCreatedDate() {
        return createdDate;
    }

    public Employee setCreatedDate(Instant createdDate) {
        this.createdDate = createdDate;
        return this;
    }

    public Instant getUpdateDate() {
        return updateDate;
    }

    public Employee setUpdateDate(Instant updateDate) {
        this.updateDate = updateDate;
        return this;
    }
}
