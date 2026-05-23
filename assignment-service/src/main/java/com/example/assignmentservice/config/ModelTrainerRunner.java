package com.example.assignmentservice.config;

import com.example.assignmentservice.service.AssignmentModelService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class ModelTrainerRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ModelTrainerRunner.class);

    private final AssignmentModelService modelService;

    public ModelTrainerRunner(AssignmentModelService modelService) {
        this.modelService = modelService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            log.info("[STARTUP] Running initial assignment model training...");
            modelService.trainModel();
            log.info("[STARTUP] Model training step finished — modelReady={} (if false, assignments use SCORING until enough history)",
                    modelService.isModelReady());
        } catch (Exception e) {
            log.warn("[STARTUP] Model training skipped or failed: {}", e.getMessage());
        }
    }
}
