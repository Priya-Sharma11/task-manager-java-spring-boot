package com.example.employeeservice.service.impl;

import com.example.employeeservice.entity.Employee;
import com.example.employeeservice.repository.EmployeeRepository;
import com.example.employeeservice.service.EmployeeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class EmployeeServiceImpl implements EmployeeService {

    private static final Logger log = LoggerFactory.getLogger(EmployeeServiceImpl.class);

    @Autowired
    private EmployeeRepository employeeRepository;

    public Employee createEmployee(Employee employee) {
        Employee saved = employeeRepository.save(employee);
        log.info("[EMPLOYEE] created id={} name={} skills={}", saved.getId(), saved.getName(), saved.getSkills());
        return saved;
    }

    public List<Employee> getAllEmployees() {
        List<Employee> all = employeeRepository.findAll();
        log.info("[EMPLOYEE] listAll: {} employee(s)", all.size());
        return all;
    }

    public List<Employee> getCandidates(List<String> skills) {
        List<Employee> candidates = employeeRepository.findBySkillsIn(skills);
        log.info("[EMPLOYEE] getCandidates skills={} -> {} match(es): {}",
                skills,
                candidates.size(),
                candidates.stream().map(e -> e.getName() + "(" + e.getId() + ")").toList());
        return candidates;
    }

    public Employee updateWorkload(String employeeId) {

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new RuntimeException("Employee not found"));

        int before = employee.getCurrentWorkload();
        employee.setCurrentWorkload(before + 1);
        Employee saved = employeeRepository.save(employee);
        log.info("[EMPLOYEE] workload increment id={} name={} {} -> {}", employeeId, saved.getName(), before, saved.getCurrentWorkload());
        return saved;
    }
}
