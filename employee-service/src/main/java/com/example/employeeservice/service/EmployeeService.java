package com.example.employeeservice.service;

import com.example.employeeservice.entity.Employee;
import org.springframework.stereotype.Service;

import java.util.List;

public interface EmployeeService {

    Employee createEmployee(Employee employee);

    List<Employee> getAllEmployees();

    List<Employee>getCandidates(List<String> skills);

    Employee updateWorkload(String employeeId);



}
