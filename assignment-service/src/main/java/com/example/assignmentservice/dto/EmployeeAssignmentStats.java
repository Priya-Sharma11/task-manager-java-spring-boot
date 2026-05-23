package com.example.assignmentservice.dto;

public class EmployeeAssignmentStats {

    private String employeeId;
    private long assignmentCount;
    private double avgSkillMatch;

    public String getEmployeeId() {
        return employeeId;
    }

    public void setEmployeeId(String employeeId) {
        this.employeeId = employeeId;
    }

    public long getAssignmentCount() {
        return assignmentCount;
    }

    public void setAssignmentCount(long assignmentCount) {
        this.assignmentCount = assignmentCount;
    }

    public double getAvgSkillMatch() {
        return avgSkillMatch;
    }

    public void setAvgSkillMatch(double avgSkillMatch) {
        this.avgSkillMatch = avgSkillMatch;
    }
}
