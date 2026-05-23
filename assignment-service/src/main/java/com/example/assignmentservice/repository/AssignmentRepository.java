package com.example.assignmentservice.repository;

import com.example.assignmentservice.dto.EmployeeAssignmentStats;
import com.example.assignmentservice.entity.AssignmentHistory;
import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface AssignmentRepository extends MongoRepository<AssignmentHistory, String> {

    /** All assignment events for a task (newest first). Use to see which employee(s) were assigned over time. */
    List<AssignmentHistory> findByTaskIdOrderByCreatedDateDesc(String taskId);

    @Aggregation(pipeline = {
            "{ $group : { _id : '$employeeId', count : { $sum : 1 }, avgSkillMatch : { $avg : '$skillMatch' } } }",
            "{ $project : { _id : 0, employeeId : '$_id', assignmentCount : '$count', avgSkillMatch : 1 } }"
    })
    List<EmployeeAssignmentStats> getAssignmentStatsByEmployee();
}
