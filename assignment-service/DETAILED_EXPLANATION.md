# Assignment Service – Detailed Explanation (Coding Level)

This document explains the assignment service at **code level**: packages, classes, method signatures, key variables, data flow, and how each part is implemented.

---

## 1. Project layout and dependencies

**Package root:** `com.example.assignmentservice`

| Path | Purpose |
|------|--------|
| `entity/` | MongoDB document: `AssignmentHistory` |
| `dto/` | Data transfer: `TaskMessage`, `Employee`, `EmployeeAssignmentStats` |
| `repository/` | Spring Data MongoDB: `AssignmentRepository` |
| `service/` | Interfaces and implementations: `AssignmentService`, `AssignmentServiceImpl`, `EmployeeClient`, `AssignmentModelService` |
| `service/impl/` | `AssignmentServiceImpl` |
| `listener/` | RabbitMQ consumer: `TaskConsumer` |
| `controller/` | REST: `AssignmentController` |
| `config/` | `RabbitMQConfig`, `ModelTrainerRunner` |

**Relevant dependencies (conceptually):** Spring Boot, Spring AMQP (RabbitMQ), Spring Data MongoDB, Smile (**DecisionTree**), RestTemplate.

**Configuration** (`src/main/resources/application.properties`):

- `server.port=8082`
- `spring.data.mongodb.uri=mongodb://localhost:27017/smart_task`
- `spring.rabbitmq.host/port/username/password`
- `task.queue=task-queue` (queue name; used when declaring the queue bean)

---

## 2. Message flow: from queue to assign

**High-level:** RabbitMQ delivers a JSON message → Spring invokes `TaskConsumer.receiveTask(TaskMessage)` → service runs `assignTask` in a virtual thread.

**Coding details:**

1. **Queue and deserialization**  
   - Queue is declared in `RabbitMQConfig.taskQueue()` using `@Value("${task.queue}")` (e.g. `task-queue`).  
   - A custom `MessageConverter` bean (`jsonMessageConverter`) deserializes the message body with `ObjectMapper.readValue(message.getBody(), TaskMessage.class)`.  
   - So the listener method receives a `TaskMessage` instance, not raw bytes.

2. **Listener method**  
   - Class: `TaskConsumer`.  
   - Method: `public void receiveTask(TaskMessage task)`.  
   - Annotation: `@RabbitListener(queues = "task-queue")` — queue name here is literal; ensure it matches `task.queue` or the queue declaration.  
   - Null check: if `task == null || task.getId() == null`, it logs and returns without calling the service.  
   - Delegation: `Thread.startVirtualThread(() -> { assignmentService.assignTask(task); })` so processing is async and the listener can keep accepting messages.  
   - Errors inside the virtual thread are caught and logged; they do not nack/requeue by default (depends on container config).

So at code level: **TaskConsumer** = “receive `TaskMessage` from queue → validate → run `assignTask(task)` in a virtual thread”.

---

## 3. AssignmentServiceImpl – full flow in code

**Interface:** `AssignmentService` has a single method: `void assignTask(TaskMessage task);`  
**Implementation:** `AssignmentServiceImpl` (in `service.impl`).

**Injected dependencies:**

- `EmployeeClient employeeClient`
- `AssignmentModelService modelService`
- `AssignmentRepository historyRepository`

**Method:** `assignTask(TaskMessage task)` — no return value; all effects are side effects (HTTP calls, DB writes, model training).

### Step-by-step (with code references)

**1. Train model before deciding**

```java
modelService.trainModel();
```

- Ensures the model is up to date (or null if not enough data) before any candidate selection.

**2. Get candidates from employee-service**

```java
List<Employee> candidates = employeeClient.getCandidates(task.getRequiredSkills());
if (candidates.isEmpty()) return;
```

- `task.getRequiredSkills()` is `List<String>` (e.g. `["Java", "Spring"]`).  
- Result is a list of `Employee` DTOs. If empty, the method exits without assigning.

**3. Load assignment counts from MongoDB (aggregation)**

```java
Map<String, Long> assignmentCountByEmployee = historyRepository.getAssignmentStatsByEmployee().stream()
    .collect(Collectors.toMap(EmployeeAssignmentStats::getEmployeeId, EmployeeAssignmentStats::getAssignmentCount, (a, b) -> a));
```

- `getAssignmentStatsByEmployee()` returns `List<EmployeeAssignmentStats>` (each has `employeeId`, `assignmentCount`, `avgSkillMatch`).  
- The code builds a map: `employeeId → assignmentCount` for use in scoring.  
- Merge function `(a, b) -> a` is used only to satisfy the collector (duplicate keys should not occur for distinct employeeIds).

**4. Score each candidate and keep the best**

```java
Employee best = null;
double bestScore = -1;
double bestSkillMatch = 0;
int bestWorkload = 0;

for (Employee emp : candidates) {
    double skillMatch = computeSkillMatch(emp, task);
    int workload = emp.getCurrentWorkload();
    long pastAssignments = assignmentCountByEmployee.getOrDefault(emp.getId(), 0L);
    double score = skillMatch / (1 + workload + pastAssignments);

    if (score > bestScore) {
        bestScore = score;
        bestSkillMatch = skillMatch;
        bestWorkload = workload;
        best = emp;
    }
}
if (best == null) return;
```

- **Skill match:** `computeSkillMatch(emp, task)` (see below) returns a value in `[0.0, 1.0]`.  
- **Score formula:** `skillMatch / (1 + workload + pastAssignments)`.  
  - Higher skill match → higher score.  
  - Higher current workload or more past assignments → lower score.  
- `best` is the candidate with the highest score; `bestSkillMatch` and `bestWorkload` are stored for the model prediction step.

**Skill match implementation:**

```java
private double computeSkillMatch(Employee emp, TaskMessage task) {
    long matchCount = task.getRequiredSkills().stream()
            .filter(emp.getSkills()::contains)
            .count();
    return (double) matchCount / task.getRequiredSkills().size();
}
```

- Counts how many of the task’s required skills the employee has.  
- Divides by the number of required skills. Example: task needs [Java, Spring], employee has [Java] → 1/2 = 0.5.

**5. Optionally override with model prediction**

```java
Employee chosen = best;
String predictedId = modelService.predictBestEmployee(bestSkillMatch, bestWorkload, task.getPriority());

if (predictedId != null) {
    Employee modelPick = candidates.stream()
            .filter(e -> e.getId().equals(predictedId))
            .findFirst()
            .orElse(null);
    if (modelPick != null) {
        chosen = modelPick;
        bestSkillMatch = computeSkillMatch(modelPick, task);
        bestScore = bestSkillMatch / (1 + modelPick.getCurrentWorkload());
        // log Selection=MODEL
    } else {
        // log Selection=SCORE, model suggested id not in candidates
        chosen = best;
    }
} else {
    // log Selection=SCORE, model not trained
}
```

- `predictBestEmployee(skillMatch, workload, priority)` returns an employee id or `null` if the model is not trained.  
- If non-null and that id is in `candidates`, `chosen` is set to that employee and `bestSkillMatch`/`bestScore` are updated for the chosen employee (for history and logging).  
- If the predicted id is not in candidates or the model is null, `chosen` stays `best`.  
- Logs make it clear whether **Selection=MODEL** or **Selection=SCORE** was used.

**6. Update workload in employee-service**

```java
employeeClient.incrementWorkload(chosen.getId());
```

- Single HTTP call to increment workload by 1 for the chosen employee.

**7. Persist assignment history**

```java
AssignmentHistory history = new AssignmentHistory();
history.setTaskId(task.getId());
history.setEmployeeId(chosen.getId());
history.setSkillMatch(bestSkillMatch);
history.setWorkload(chosen.getCurrentWorkload());
history.setPriority(task.getPriority());
historyRepository.save(history);

log.info("Task assigned — taskId={} employeeName={} employeeId={}", task.getId(), chosen.getName(), chosen.getId());
```

- No id set on `history`; MongoDB (and Spring Data) will generate it.  
- `createdDate` and `updateDate` are set by MongoDB auditing (`@CreatedDate`, `@LastModifiedDate`).  
- The **log line** is how you see **which employee** was assigned in the **assignment-service console** (no HTTP callback to task-service).

**8. Retrain model**

```java
modelService.trainModel();
```

- So the next assignment can use the updated history.

---

## 4. EmployeeClient – HTTP calls (code)

**Class:** `com.example.assignmentservice.service.EmployeeClient`  
**Component:** `@Component`, single `RestTemplate` instance: `new RestTemplate()`.

**Method 1: getCandidates**

```java
public List<Employee> getCandidates(List<String> skills) {
    String skillParams = String.join("&skills=", skills);
    String url = "http://localhost:8083/employees/candidates?skills=" + skillParams;
    ResponseEntity<List<Employee>> response = restTemplate.exchange(
            url, HttpMethod.GET, null,
            new ParameterizedTypeReference<List<Employee>>() {});
    return response.getBody();
}
```

- Builds URL like `http://localhost:8083/employees/candidates?skills=Java&skills=Spring`.  
- No error handling here: non-2xx or network errors will propagate.  
- Returns the list of employees returned by employee-service (or throws).

**Method 2: incrementWorkload**

```java
public void incrementWorkload(String employeeId) {
    String url = "http://localhost:8083/employees/" + employeeId + "/workload";
    restTemplate.put(url, null);
}
```

- PUT to `http://localhost:8083/employees/{id}/workload` with no body.  
- Employee-service is expected to increment that employee’s workload by 1.

**Note:** Base URL is hardcoded (`localhost:8083`). In production you would typically use `@Value` or a config property.

---

## 5. AssignmentRepository and MongoDB aggregation (code)

**Interface:** `AssignmentRepository extends MongoRepository<AssignmentHistory, String>`  
- Entity: `AssignmentHistory`, id type: `String`.  
- Inherited methods used: `save(AssignmentHistory)`, `findAll()`.

**Custom aggregation:**

```java
@Aggregation(pipeline = {
    "{ $group : { _id : '$employeeId', count : { $sum : 1 }, avgSkillMatch : { $avg : '$skillMatch' } } }",
    "{ $project : { _id : 0, employeeId : '$_id', assignmentCount : '$count', avgSkillMatch : 1 } }"
})
List<EmployeeAssignmentStats> getAssignmentStatsByEmployee();
```

- **Stage 1 – $group:** Groups by `employeeId` (`_id`), computes `count` (number of assignments) and `avgSkillMatch` (average of `skillMatch`).  
- **Stage 2 – $project:** Renames for the DTO: `_id` → `employeeId`, `count` → `assignmentCount`, keeps `avgSkillMatch`, drops MongoDB `_id` from the output.  
- Spring Data maps the result to `EmployeeAssignmentStats` (fields: `employeeId`, `assignmentCount`, `avgSkillMatch`).

So in code: **AssignmentRepository** = “save one assignment”, “find all for model training”, and “run this aggregation and return list of stats per employee”.

---

## 6. AssignmentModelService – training and prediction (code)

**Class:** `AssignmentModelService` (`@Service`).  
**Dependency:** `AssignmentRepository historyRepository`.  
**State:** `RandomForest model;` and `String[] employeeClasses;` (employee id per class index).  
**Constant:** `MIN_SAMPLES_TO_TRAIN = 10`.

**trainModel()**

1. Load data: `List<AssignmentHistory> history = historyRepository.findAll();`  
2. If empty or `history.size() < 10`, log and return (model remains null).  
3. Build stable mapping `employeeId → class index` using insertion order (`LinkedHashMap`), and `employeeClasses = employeeToClass.keySet().toArray(new String[0])`.  
4. Fill arrays: `skillMatch[]`, `workload[]`, `priority[]`, `label[]` (label = class index for that row).  
5. Build Smile `DataFrame` with columns: `skillMatch`, `workload`, `priority`, `employeeClass` (label).  
6. `Formula.of("employeeClass", new String[]{"skillMatch", "workload", "priority"})` → predict `employeeClass` from the three features.  
7. `model = RandomForest.fit(formula, df);`  
8. On any exception: log, set `model = null`, `employeeClasses = null` (fallback to score-based selection).

So in code: **Training** = “get all AssignmentHistory → if ≥10 samples, build label mapping and DataFrame → fit RandomForest; otherwise or on error, leave model null”.

**predictBestEmployee(double skillMatch, int workload, int priority)**

1. If `model == null || employeeClasses == null`, return `null`.  
2. Build a single-row DataFrame with the three features.  
3. `model.predict(row)` returns `int[]`; take `predictions[0]` as class index.  
4. Return `employeeClasses[classIndex]` (the employee id string).

So in code: **Prediction** = “if model exists, run features through RandomForest and map class index back to employee id; otherwise null”.

---

## 7. Data shapes (entities and DTOs)

**TaskMessage** (from queue)

- `String id`, `String description`, `List<String> requiredSkills`, `int priority`.  
- Used only as input to `assignTask`; no persistence in this service.

**Employee** (from employee-service)

- `String id`, `String name`, `List<String> skills`, `int currentWorkload`, `double performanceScore`.  
- Used for candidates and for chosen employee; not stored in assignment-service DB.

**AssignmentHistory** (MongoDB document, collection `assignment_history`)

- `String id` (MongoDB `_id`), `String taskId`, `String employeeId`, `double skillMatch`, `int workload`, `int priority`.  
- `Instant createdDate`, `Instant updateDate` (set by MongoDB auditing).  
- One document per assignment; written by `historyRepository.save(history)`.

**EmployeeAssignmentStats** (aggregation result)

- `String employeeId`, `long assignmentCount`, `double avgSkillMatch`.  
- Built by the repository aggregation; used to build `assignmentCountByEmployee` in the service.

---

## 8. RabbitMQConfig (code)

- **Queue bean:** `Queue taskQueue()` — durable queue with name from `task.queue`.  
- **MessageConverter bean:** `jsonMessageConverter()` — implements `MessageConverter`:  
  - `fromMessage(Message message)`: `objectMapper.readValue(message.getBody(), TaskMessage.class)`.  
  - `toMessage`: throws `UnsupportedOperationException` (consumer only).  
- Spring Boot uses the single `MessageConverter` bean for RabbitMQ; the listener receives a `TaskMessage` because of this.

**Note:** The listener uses the literal `"task-queue"` in `@RabbitListener(queues = "task-queue")`. If you change `task.queue` in properties, you may need to align the listener (e.g. use a property in a custom listener container or keep names in sync).

---

## 9. AssignmentController (code)

- **Base path:** `@RequestMapping("/assignments")`.  
- **Endpoint:** `GET /assignments/stats` → `getAssignmentStats()`.  
- Implementation: `return assignmentRepository.getAssignmentStatsByEmployee();`  
- Returns the same aggregation result (list of `EmployeeAssignmentStats`) as used internally for scoring — useful for dashboards or debugging.

---

## 10. ModelTrainerRunner (code)

- **Type:** `@Component` implementing `ApplicationRunner`.  
- **Constructor:** Injects `AssignmentModelService modelService`.  
- **run(ApplicationArguments args):** Calls `modelService.trainModel();` and logs.  
- So at **startup**, the model is trained once if there is enough history; then it is trained again before and after each assignment inside `assignTask`.

---

## 11. End-to-end flow (code-level summary)

```
RabbitMQ message (JSON)
  → RabbitMQConfig.jsonMessageConverter().fromMessage() → TaskMessage
  → TaskConsumer.receiveTask(TaskMessage)
      → Thread.startVirtualThread(() -> assignmentService.assignTask(task))
          → AssignmentServiceImpl.assignTask(task)
              1. modelService.trainModel()
              2. employeeClient.getCandidates(task.getRequiredSkills())  → List<Employee>
              3. historyRepository.getAssignmentStatsByEmployee()        → List<EmployeeAssignmentStats>
              4. Map<String,Long> assignmentCountByEmployee + for each candidate: score, pick best
              5. modelService.predictBestEmployee(...)                  → optional override to chosen
              6. employeeClient.incrementWorkload(chosen.getId())
              7. new AssignmentHistory(); set fields; historyRepository.save(history)
              8. log taskId + employeeName + employeeId
              9. modelService.trainModel()
```

If you need to change **how** assignment works (e.g. scoring formula, when to use the model, or what is stored), the main place to look is **AssignmentServiceImpl.assignTask** and the repository/aggregation in **AssignmentRepository**.
