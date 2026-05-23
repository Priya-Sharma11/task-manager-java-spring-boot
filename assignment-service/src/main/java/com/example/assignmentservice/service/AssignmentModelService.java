package com.example.assignmentservice.service;

import com.example.assignmentservice.entity.AssignmentHistory;
import com.example.assignmentservice.repository.AssignmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import smile.classification.DecisionTree;
import smile.data.DataFrame;
import smile.data.formula.Formula;
import smile.data.vector.DoubleVector;
import smile.data.vector.IntVector;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Trains a decision tree on assignment history to predict employee from (skillMatch, workload, priority).
 * Uses {@link DecisionTree} instead of RandomForest to avoid Smile's multiclass OOB bug (binary metrics
 * applied when OOB samples contain only two class indices that are not 0 and 1).
 */
@Service
public class AssignmentModelService {

    private static final Logger log = LoggerFactory.getLogger(AssignmentModelService.class);

    private DecisionTree model;
    private String[] employeeClasses;

    @Autowired
    private AssignmentRepository historyRepository;

    private static final int MIN_SAMPLES_TO_TRAIN = 10;
    public void trainModel() {
        List<AssignmentHistory> history = historyRepository.findAll();

        if (history.isEmpty()) {
            log.info("[MODEL] No assignment history yet — decision tree not trained; assignments will use SCORING only");
            return;
        }

        if (history.size() < MIN_SAMPLES_TO_TRAIN) {
            log.info("[MODEL] Not enough history to train (have {} rows, need {}) — using SCORING only until more assignments exist",
                    history.size(), MIN_SAMPLES_TO_TRAIN);
            return;
        }
        Map<String, Integer> employeeToClass = new LinkedHashMap<>();
        for (AssignmentHistory h : history) {
            employeeToClass.putIfAbsent(h.getEmployeeId(), employeeToClass.size());
        }
        employeeClasses = employeeToClass.keySet().toArray(new String[0]);
        //features array
        int n = history.size();
        double[] skillMatch = new double[n];
        double[] workload = new double[n];
        double[] priority = new double[n];
        int[] label = new int[n]; ///empid

        for (int i = 0; i < n; i++) {
            AssignmentHistory h = history.get(i);
            skillMatch[i] = h.getSkillMatch();
            workload[i] = h.getWorkload();
            priority[i] = h.getPriority();
            label[i] = employeeToClass.get(h.getEmployeeId());
        }
    //create data tables
        try {
            DataFrame df = DataFrame.of(
                    DoubleVector.of("skillMatch", skillMatch),
                    DoubleVector.of("workload", workload),
                    DoubleVector.of("priority", priority),
                    IntVector.of("employeeClass", label)
            );
            //traiin on basis of features
            Formula formula = Formula.of("employeeClass", new String[]{"skillMatch", "workload", "priority"});

            model = DecisionTree.fit(formula, df);
            log.info("[MODEL] Decision tree trained — {} samples, {} employee classes (MODEL can be used for prediction)", n, employeeClasses.length);
        } catch (Exception e) {
            log.warn("[MODEL] Training failed: {} — assignments will use SCORING only", e.getMessage());
            model = null;
            employeeClasses = null;
        }
    }

    public String predictBestEmployee(double skillMatch, int workload, int priority) {
        if (model == null || employeeClasses == null) {
            log.info("[MODEL] predictBestEmployee skipped (no trained model) — caller should use SCORING");
            return null;
        }

        DataFrame row = DataFrame.of(
                DoubleVector.of("skillMatch", new double[]{skillMatch}),
                DoubleVector.of("workload", new double[]{(double) workload}),
                DoubleVector.of("priority", new double[]{(double) priority})
        );

        int[] predictions = model.predict(row);
        int classIndex = predictions[0];
        String predictedEmployeeId = employeeClasses[classIndex];
        log.info("[MODEL] predictBestEmployee features skillMatch={} workload={} priority={} -> predicted employeeId={}",
                skillMatch, workload, priority, predictedEmployeeId);
        return predictedEmployeeId;
    }

    public boolean isModelReady() {
        return model != null && employeeClasses != null;
    }
}
