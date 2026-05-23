package com.example.assignmentservice.service.impl;

import com.example.assignmentservice.dto.Employee;
import com.example.assignmentservice.dto.EmployeeAssignmentStats;
import com.example.assignmentservice.dto.TaskMessage;
import com.example.assignmentservice.entity.AssignmentHistory;
import com.example.assignmentservice.repository.AssignmentRepository;
import com.example.assignmentservice.service.AssignmentModelService;
import com.example.assignmentservice.service.AssignmentService;
import com.example.assignmentservice.service.EmployeeClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AssignmentServiceImpl implements AssignmentService {

    private static final Logger log = LoggerFactory.getLogger(AssignmentServiceImpl.class);

    @Autowired
    private EmployeeClient employeeClient;

    @Autowired
    private AssignmentModelService modelService;

    @Autowired
    private AssignmentRepository historyRepository;

    @Override
    public void assignTask(TaskMessage task) {
        log.info("========== ASSIGNMENT START ========== taskId={} priority={} requiredSkills={}",
                task.getId(), task.getPriority(), task.getRequiredSkills());

        log.info("[ASSIGN] Step 1/5: training/updating decision tree (if enough history)...");
        modelService.trainModel();
        log.info("[ASSIGN] Model ready for prediction: {}", modelService.isModelReady());

        log.info("[ASSIGN] Step 2/5: fetching candidates from employee-service for skills {} ...", task.getRequiredSkills());
        List<Employee> candidates = employeeClient.getCandidates(task.getRequiredSkills());

        if (candidates == null || candidates.isEmpty()) {
            log.warn("[ASSIGN] ABORT taskId={} — no employees match required skills {}. Nothing assigned.",
                    task.getId(), task.getRequiredSkills());
            return;
        }
        log.info("[ASSIGN] Found {} candidate(s): {}",
                candidates.size(),
                candidates.stream().map(e -> e.getName() + "(" + e.getId() + ")").collect(Collectors.joining(", ")));

        /*
         * One decision path per assignment (MODEL xor SCORING for the final pick):
         * - If the tree is trained, we try MODEL only: one prediction from features of the candidate with highest skillMatch.
         * - If that prediction is not a valid candidate (or model not ready), we use SCORING only for this task.
         * We do not run the full scoring ranking first when MODEL succeeds.
         */
        Employee chosen;
        double bestSkillMatch;
        String decisionSource;
        String decisionReason;

        if (modelService.isModelReady()) {
            Employee featureSource = pickCandidateWithHighestSkillMatch(candidates, task);
            double featureSkillMatch = computeSkillMatch(featureSource, task);
            int featureWorkload = featureSource.getCurrentWorkload();
            log.info("[ASSIGN] Step 3/5: MODEL path — predicting from features (skillMatch={} from highest-skillMatch candidate {}, workload={}, priority={})",
                    String.format("%.4f", featureSkillMatch), featureSource.getName(), featureWorkload, task.getPriority());

            String predictedId = modelService.predictBestEmployee(featureSkillMatch, featureWorkload, task.getPriority());
            Employee modelPick = predictedId == null ? null : candidates.stream()
                    .filter(e -> e.getId().equals(predictedId))
                    .findFirst()
                    .orElse(null);

            if (modelPick != null) {
                chosen = modelPick;
                bestSkillMatch = computeSkillMatch(modelPick, task);
                decisionSource = "MODEL";
                decisionReason = "decision tree predicted employeeId " + predictedId + " (features from highest skillMatch eligible employee)";
                log.info("[DECISION] MODEL — taskId={} assigned name={} id={}. {}", task.getId(), chosen.getName(), chosen.getId(), decisionReason);
            } else {
                log.warn("[ASSIGN] MODEL path produced no valid candidate (predictedId={}); falling back to SCORING only for this task", predictedId);
                ScoringPick scoring = pickByScoring(candidates, task, loadAssignmentCountsByEmployee());
                chosen = scoring.employee();
                bestSkillMatch = scoring.skillMatch();
                decisionSource = "SCORING";
                decisionReason = predictedId == null
                        ? "model returned null; used SCORING only"
                        : "model predicted id " + predictedId + " not in candidate list; used SCORING only";
                log.info("[DECISION] SCORING (fallback) — taskId={} name={} id={}. {}", task.getId(), chosen.getName(), chosen.getId(), decisionReason);
            }
        } else {
            log.info("[ASSIGN] Step 3/5: SCORING path — model not trained; ranking candidates by score");
            ScoringPick scoring = pickByScoring(candidates, task, loadAssignmentCountsByEmployee());
            chosen = scoring.employee();
            bestSkillMatch = scoring.skillMatch();
            decisionSource = "SCORING";
            decisionReason = "model not trained — highest score among candidates (skillMatch / (1 + workload + pastAssignments))";
            log.info("[DECISION] SCORING — taskId={} name={} id={} score={}. {}",
                    task.getId(), chosen.getName(), chosen.getId(), String.format("%.4f", scoring.score()), decisionReason);
        }

        log.info("[ASSIGN] Step 4/5: increment workload + save history ...");
        employeeClient.incrementWorkload(chosen.getId());

        AssignmentHistory history = new AssignmentHistory();
        history.setTaskId(task.getId());
        history.setEmployeeId(chosen.getId());
        history.setEmployeeName(chosen.getName());
        history.setSkillMatch(bestSkillMatch);
        history.setWorkload(chosen.getCurrentWorkload());
        history.setPriority(task.getPriority());

        historyRepository.save(history);

        log.info("========== ASSIGNMENT COMPLETE ========== taskId={} employeeName={} employeeId={} decisionSource={} ({})",
                task.getId(), chosen.getName(), chosen.getId(), decisionSource, decisionReason);

        log.info("[ASSIGN] Step 5/5: retraining model with new history...");
        modelService.trainModel();

        log.info("========== ASSIGNMENT END ========== taskId={}", task.getId());
    }

    private Map<String, Long> loadAssignmentCountsByEmployee() {
        log.info("[ASSIGN] loading past assignment counts per employee (MongoDB aggregation)...");
        return historyRepository.getAssignmentStatsByEmployee().stream()
                .collect(Collectors.toMap(EmployeeAssignmentStats::getEmployeeId, EmployeeAssignmentStats::getAssignmentCount, (a, b) -> a));
    }

    /**
     * Candidate whose skill overlap with the task is largest (tie: first in list). Used only to build feature vector for the model.
     */
    private Employee pickCandidateWithHighestSkillMatch(List<Employee> candidates, TaskMessage task) {
        Employee best = candidates.get(0);
        double bestSm = computeSkillMatch(best, task);
        for (int i = 1; i < candidates.size(); i++) {
            Employee emp = candidates.get(i);
            double sm = computeSkillMatch(emp, task);
            if (sm > bestSm) {
                bestSm = sm;
                best = emp;
            }
        }
        return best;
    }

    private ScoringPick pickByScoring(List<Employee> candidates, TaskMessage task, Map<String, Long> assignmentCountByEmployee) {
        log.info("[ASSIGN] SCORING each candidate (skillMatch / (1 + workload + pastAssignments))...");
        Employee best = null;
        double bestScore = -1;
        double bestSkillMatch = 0;

        for (Employee emp : candidates) {
            double skillMatch = computeSkillMatch(emp, task);
            int workload = emp.getCurrentWorkload();
            long pastAssignments = assignmentCountByEmployee.getOrDefault(emp.getId(), 0L);
            double score = skillMatch / (1 + workload + pastAssignments);

            log.info("[SCORING] candidate name={} id={} skillMatch={} workload={} pastAssignments={} -> score={}",
                    emp.getName(), emp.getId(), String.format("%.4f", skillMatch), workload, pastAssignments, String.format("%.4f", score));

            if (score > bestScore) {
                bestScore = score;
                bestSkillMatch = skillMatch;
                best = emp;
            }
        }

        log.info("[SCORING] Best by score: name={} id={} score={}", best.getName(), best.getId(), String.format("%.4f", bestScore));
        return new ScoringPick(best, bestSkillMatch, bestScore);
    }

    private record ScoringPick(Employee employee, double skillMatch, double score) {}

    private double computeSkillMatch(Employee emp, TaskMessage task) {
        long matchCount = task.getRequiredSkills().stream()
                .filter(emp.getSkills()::contains)
                .count();

        return (double) matchCount / task.getRequiredSkills().size();
    }
}
