package com.example.taskservice.client;

import com.example.taskservice.dto.AssignmentHistoryEntry;
import com.example.taskservice.exception.TaskApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.List;

@Component
public class AssignmentHistoryClient {

    private static final Logger log = LoggerFactory.getLogger(AssignmentHistoryClient.class);

    private final RestTemplate restTemplate;

    @Value("${assignment-service.base-url:http://localhost:8082}")
    private String baseUrl;

    public AssignmentHistoryClient(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }


    public List<AssignmentHistoryEntry> getHistoryForTask(String taskId) {
        String url = baseUrl.replaceAll("/$", "") + "/assignments/history/task/" + taskId;
        log.debug("[HTTP->assignment-service] GET {}", url);
        try {
            ResponseEntity<List<AssignmentHistoryEntry>> response = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    null,
                    new ParameterizedTypeReference<List<AssignmentHistoryEntry>>() {}
            );
            List<AssignmentHistoryEntry> body = response.getBody();
            if (body == null) {
                return Collections.emptyList();
            }
            return body;
        } catch (RestClientException e) {
            log.warn("[HTTP->assignment-service] GET history failed: {}", e.getMessage());
            throw new TaskApiException(
                    "Cannot reach assignment-service at " + baseUrl + ": " + e.getMessage(),
                    HttpStatus.BAD_GATEWAY);
        }
    }
}
