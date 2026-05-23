# Assignment Service — Class-by-class guide (concepts + code)

This document walks through **every production class** in `assignment-service`: what it does, which concepts it uses, and how it fits the **assign-task** pipeline.

---

## Concepts used in this service

| Concept | Where it appears |
|--------|-------------------|
| **Layered architecture** | `controller` (HTTP API) → `repository` (data) + `service` (business logic) + `listener` (async entry) |
| **Dependency injection (IoC)** | Spring `@Autowired`, constructor injection (`ModelTrainerRunner`) |
| **Message-driven / event-driven** | RabbitMQ: task-service publishes; `TaskConsumer` subscribes |
| **Synchronous HTTP between services** | `EmployeeClient` → employee-service (8083) |
| **Document store** | MongoDB + Spring Data `@Document`, `MongoRepository` |
| **Derived queries + aggregation** | `AssignmentRepository` method name + `@Aggregation` |
| **Strategy / rule-based scoring** | `AssignmentServiceImpl`: explicit formula for candidate score |
| **Supervised ML (classification)** | Smile **DecisionTree**: features → predicted `employeeId` (class label) |
| **Virtual threads (Java 21)** | `Thread.startVirtualThread` so the listener thread is not blocked |
| **Auditing** | `@EnableMongoAuditing`, `@CreatedDate` / `@LastModifiedDate` on `AssignmentHistory` |
| **Jackson JSON** | `ObjectMapper` + `JavaTimeModule` for Rabbit message bodies with `Instant` |

---

## 1. `AssignmentServiceApplication`

**Path:** `.../AssignmentServiceApplication.java`

**Role:** Spring Boot entry point.

**Code:**
- `@SpringBootApplication` — enables auto-configuration, component scan, embedded Tomcat.
- `@EnableMongoAuditing` — lets Spring set `createdDate` / `updateDate` on `AssignmentHistory` when saved.

**Concepts:** Spring Boot bootstrap, MongoDB auditing.

---

## 2. `RabbitMQConfig`

**Path:** `.../config/RabbitMQConfig.java`

**Role:** Declare the **durable queue** and **custom JSON → `TaskMessage`** conversion.

**Code-level behavior:**
- `taskQueue()` — `new Queue(taskQueueName, true)` → queue survives broker restart (`true` = durable).
- `jsonMessageConverter()` — anonymous `MessageConverter`:
  - **`fromMessage`:** `ObjectMapper.readValue(body, TaskMessage.class)` so the listener method can take `TaskMessage` directly.
  - Registers **`JavaTimeModule`** and disables date timestamps so `deadline` etc. deserialize as ISO-8601.
  - **`toMessage`:** unsupported — this service **only consumes** (task-service publishes).

**Concepts:** Spring AMQP, message deserialization, shared queue name with task-service (`task.queue`).

---

## 3. `ModelTrainerRunner`

**Path:** `.../config/ModelTrainerRunner.java`

**Role:** Run **one training pass** when the app finishes starting.

**Code:**
- Implements `ApplicationRunner` → `run()` executes after the context is up.
- Calls `modelService.trainModel()` then logs `isModelReady()`.

**Concepts:** Spring Boot startup hooks, eager model warm-up (so first assignment may already have a tree if history ≥ threshold).

---

## 4. `TaskConsumer`

**Path:** `.../listener/TaskConsumer.java`

**Role:** **Entry point** for each assignment job from RabbitMQ.

**Code-level flow:**
1. `@RabbitListener(queues = "task-queue")` — must match the queue name used at runtime (same as `task.queue` property).
2. Validates `task` / `task.getId()`; logs receipt.
3. **`Thread.startVirtualThread(() -> { ... })`** — runs `assignmentService.assignTask(task)` **off** the AMQP listener thread:
   - **Why:** avoids blocking the Rabbit consumer thread for long work (HTTP + Mongo + ML).
   - **Concept:** Project Loom–style lightweight threads (Java 21).
4. try/catch logs `[TaskConsumer] FAILED` with stack trace on any exception.

**Concepts:** `@RabbitListener`, virtual threads, fire-and-forget async processing inside the service.

---

## 5. `AssignmentController`

**Path:** `.../controller/AssignmentController.java`

**Role:** **Read-only REST API** for observability (assignment is **not** triggered via HTTP here).

| Endpoint | Method | Implementation |
|----------|--------|----------------|
| `/assignments/stats` | GET | `assignmentRepository.getAssignmentStatsByEmployee()` — per-employee counts (aggregation). |
| `/assignments/history/task/{taskId}` | GET | `findByTaskIdOrderByCreatedDateDesc` — newest assignment events first. |

**Concepts:** `@RestController`, Spring Data repository delegation, used by **task-service** polling after `request-assignment`.

---

## 6. `AssignmentService` (interface)

**Path:** `.../service/AssignmentService.java`

**Role:** Contract for the core operation: `void assignTask(TaskMessage task)`.

**Concepts:** Interface-based design, easier testing and swapping implementations.

---

## 7. `AssignmentServiceImpl`

**Path:** `.../service/impl/AssignmentServiceImpl.java`

**Role:** **Orchestrates** the full assignment algorithm (**MODEL xor SCORING** for the final employee, then persistence + side effects).

### Step-by-step (maps to log lines `[ASSIGN] Step …`)

1. **Train / refresh model** — `modelService.trainModel()`  
   - Uses **all** rows in `assignment_history`. If count &lt; `MIN_SAMPLES_TO_TRAIN` (10), model stays null → **SCORING path** only.

2. **Candidates** — `employeeClient.getCandidates(task.getRequiredSkills())`  
   - Delegates to employee-service. Empty → **ABORT** (no `AssignmentHistory` row).

3. **Choose employee (one path per task)**  
   - **If `modelService.isModelReady()`:** **MODEL path** — `pickCandidateWithHighestSkillMatch` supplies **(skillMatch, workload, priority)** for **one** `predictBestEmployee` call. If the predicted `employeeId` is in **`candidates`**, that employee is **`chosen`** and the **SCORING loop is not run**.  
   - **Else** (model not ready, or prediction null / id not in list): **SCORING path** — `loadAssignmentCountsByEmployee()` + `pickByScoring` (same score formula as before). **`chosen`** = highest score.

4. **Side effects** — `employeeClient.incrementWorkload(chosen.getId())`  
   - Keeps employee-service’s workload in sync.

5. **Persist** — build `AssignmentHistory` (taskId, employeeId, employeeName, skillMatch, workload, priority) → `historyRepository.save(history)`.

6. **Retrain** — `modelService.trainModel()` again so the new row is included for the next task.

**Concepts:** orchestration, **mutually exclusive decision** (model vs scoring for the pick, with scoring as **fallback** when the model is unusable), rule-based scoring, **guardrail** (model prediction must name someone in `candidates`), transactional side effect ordering across services.

---

## 8. `AssignmentModelService`

**Path:** `.../service/AssignmentModelService.java`

**Role:** **Train and run** a Smile **DecisionTree** classifier.

### Training (`trainModel`)

- Loads `historyRepository.findAll()`.
- Builds **numeric features** per row: `skillMatch`, `workload`, `priority`.
- **Label:** `employeeId` mapped to integer class index (`LinkedHashMap` preserves stable class order → `employeeClasses` array).
- **`DecisionTree.fit(formula, df)`** with formula `employeeClass ~ skillMatch + workload + priority`.
- If training throws, model is cleared (`null`).

**Why DecisionTree (not RandomForest in comments):** avoids Smile multiclass OOB metric issues mentioned in the class Javadoc.

### Prediction (`predictBestEmployee`)

- Builds a one-row `DataFrame` with the same feature names.
- `model.predict(row)` → class index → **`employeeClasses[index]`** = Mongo `employeeId` string.

**Concepts:** supervised learning, classification, feature vector, label encoding, in-memory model (not serialized to disk in this code).

---

## 9. `EmployeeClient`

**Path:** `.../service/EmployeeClient.java`

**Role:** **HTTP client** to employee-service (hardcoded `http://localhost:8083`).

| Method | HTTP | Purpose |
|--------|------|---------|
| `getCandidates(skills)` | GET `/employees/candidates?skills=...` | Returns list of `Employee` DTOs (JSON deserialized by `RestTemplate`). |
| `incrementWorkload(employeeId)` | PUT `/employees/{id}/workload` | Increments workload after assignment. |

**Null body** on GET → returns `Collections.emptyList()` (defensive).

**Concepts:** **microservice integration**, `RestTemplate`, `ParameterizedTypeReference` for generic `List<Employee>` response.

---

## 10. `AssignmentRepository`

**Path:** `.../repository/AssignmentRepository.java`

**Role:** Spring Data MongoDB repository for `AssignmentHistory`.

| Method | Mechanism |
|--------|-----------|
| `findByTaskIdOrderByCreatedDateDesc` | **Query derivation** from method name (`OrderByCreatedDateDesc`). |
| `getAssignmentStatsByEmployee` | **`@Aggregation`** pipeline: `$group` by `employeeId`, count + average skillMatch, `$project` to DTO field names. |

**Concepts:** `MongoRepository`, derived queries, MongoDB aggregation API via Spring Data.

---

## 11. `AssignmentHistory` (entity)

**Path:** `.../entity/AssignmentHistory.java`

**Role:** MongoDB document in collection **`assignment_history`**.

**Fields:** `taskId`, `employeeId`, `employeeName` (denormalized for APIs), `skillMatch`, `workload`, `priority`, audit timestamps.

**Concepts:** `@Document`, `@Id`, `@CreatedDate` / `@LastModifiedDate` with `@EnableMongoAuditing`.

---

## 12. DTOs

### `TaskMessage`

**Path:** `.../dto/TaskMessage.java`

Payload from RabbitMQ (mirrors task fields needed for assignment): `id`, `description`, `requiredSkills`, `priority`, `deadline`.

### `Employee`

**Path:** `.../dto/Employee.java`

Mirror of employee-service JSON for `RestTemplate` deserialization.

### `EmployeeAssignmentStats`

**Path:** `.../dto/EmployeeAssignmentStats.java`

Output shape for aggregation: `employeeId`, `assignmentCount`, `avgSkillMatch`.

**Concepts:** DTO pattern, decouple persistence entity from HTTP/Rabbit payloads.

---

## 13. Tests

**Path:** `src/test/.../AssignmentServiceApplicationTest.java`

Typical `@SpringBootTest` **context load** smoke test.

---

## End-to-end sequence (one task)

```
task-service  →  RabbitMQ (task-queue)  →  TaskConsumer.receiveTask
                                              → virtual thread
                                              → AssignmentServiceImpl.assignTask
                                                    → AssignmentModelService.trainModel
                                                    → EmployeeClient.getCandidates
                                                    → AssignmentRepository.getAssignmentStatsByEmployee
                                                    → score loop + optional predictBestEmployee
                                                    → EmployeeClient.incrementWorkload
                                                    → AssignmentRepository.save(AssignmentHistory)
                                                    → trainModel again
```

---

## Configuration reference

`application.properties`: port **8082**, MongoDB **smart_task**, RabbitMQ defaults, `task.queue=task-queue`, logging levels (`smile=WARN` to reduce library noise).

---

*For a shorter narrative, see `SIMPLE_EXPLANATION.md`. For an older alternate write-up, see `DETAILED_EXPLANATION.md` (verify code if anything disagrees with this file).*
