package com.example.assignmentservice.dto;

import java.util.List;

public class Employee {

    private String id;
    private String name;
    private List<String> skills;
    private int currentWorkload;
    private double performanceScore;

    public Employee() {}

    public Employee(String id, String name, List<String> skills, int currentWorkload, double performanceScore) {
        this.id = id;
        this.name = name;
        this.skills = skills;
        this.currentWorkload = currentWorkload;
        this.performanceScore = performanceScore;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public List<String> getSkills() {
        return skills;
    }

    public void setSkills(List<String> skills) {
        this.skills = skills;
    }

    public int getCurrentWorkload() {
        return currentWorkload;
    }

    public void setCurrentWorkload(int currentWorkload) {
        this.currentWorkload = currentWorkload;
    }

    public double getPerformanceScore() {
        return performanceScore;
    }

    public void setPerformanceScore(double performanceScore) {
        this.performanceScore = performanceScore;
    }
}
