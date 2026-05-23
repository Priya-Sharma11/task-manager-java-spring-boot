package com.example.employeeservice.controller;

import com.example.employeeservice.entity.Employee;
import com.example.employeeservice.service.EmployeeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/employees")
public class EmployeeController {

    @Autowired
    private EmployeeService employeeService;

    @PostMapping
    public Employee createEmployee(@RequestBody Employee employee) {
        return employeeService.createEmployee(employee);
    }

    @GetMapping
    public List<Employee> getAllEmployees() {
        return employeeService.getAllEmployees();
    }

    @GetMapping("/candidates")
    public List<Employee> getCandidates(@RequestParam("skills") List<String> skills) {
        return employeeService.getCandidates(skills);
    }

    @PutMapping("/{id}/workload")
    public Employee incrementWorkload(@PathVariable("id") String id) {
        return employeeService.updateWorkload(id);
    }
}
