package com.example.assignmentservice.service;

import com.example.assignmentservice.dto.Employee;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.List;

@Component
public class EmployeeClient {

    private static final Logger log = LoggerFactory.getLogger(EmployeeClient.class);

    private final RestTemplate restTemplate = new RestTemplate();

    public List<Employee> getCandidates(List<String> skills) {
        String skillParams = String.join("&skills=", skills);
        String url = "http://localhost:8083/employees/candidates?skills=" + skillParams;
        log.info("[HTTP->employee-service] GET {} (skills={})", url, skills);

        ResponseEntity<List<Employee>> response = restTemplate.exchange(
                url,
                HttpMethod.GET,
                null,
                new ParameterizedTypeReference<List<Employee>>() {}
        );

        List<Employee> body = response.getBody();
        if (body == null) {
            log.warn("[HTTP<-employee-service] candidates response body was null; treating as empty list");
            return Collections.emptyList();
        }
        log.info("[HTTP<-employee-service] candidates response: {} employee(s)", body.size());
        return body;
    }

    public void incrementWorkload(String employeeId) {
        String url = "http://localhost:8083/employees/" + employeeId + "/workload";
        log.info("[HTTP->employee-service] PUT {} (increment workload)", url);
        restTemplate.put(url, null);
        log.info("[HTTP<-employee-service] workload increment done for employeeId={}", employeeId);
    }
}
