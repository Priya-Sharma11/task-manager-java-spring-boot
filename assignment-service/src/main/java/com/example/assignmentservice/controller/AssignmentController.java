package com.example.assignmentservice.controller;

import com.example.assignmentservice.dto.EmployeeAssignmentStats;
import com.example.assignmentservice.entity.AssignmentHistory;
import com.example.assignmentservice.repository.AssignmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/assignments")
public class AssignmentController {

    private static final Logger log = LoggerFactory.getLogger(AssignmentController.class);

    @Autowired
    private AssignmentRepository assignmentRepository;

    @GetMapping("/stats")
    public List<EmployeeAssignmentStats> getAssignmentStats() {
        log.info("[API] GET /assignments/stats");
        return assignmentRepository.getAssignmentStatsByEmployee();
    }

    @GetMapping("/history/task/{taskId}")
    public List<AssignmentHistory> getHistoryForTask(@PathVariable("taskId") String taskId) {
        log.info("[API] GET /assignments/history/task/{}", taskId);
        return assignmentRepository.findByTaskIdOrderByCreatedDateDesc(taskId);
    }
}
