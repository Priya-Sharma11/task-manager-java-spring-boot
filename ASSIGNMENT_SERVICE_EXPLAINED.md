# Assignment Service – Step-by-Step Class-by-Class Explanation

This document walks through the **assignment-service** only: what each class does, in what order things run, and how they fit together.

---

## 1. Where does assignment-service sit in the flow?

- **Task-service** saves a task and sends a message to the RabbitMQ queue **task-queue**.
- **Assignment-service** is the only consumer of that queue. When a message arrives, it runs the “assign task” logic.
- That logic calls **employee-service** over HTTP (get candidates, increment workload) and saves results in **MongoDB** (assignment_history).

So: **assignment-service = queue consumer + orchestration + history storage**. No other service listens to task-queue.

---

## 2. Class-by-class (step-by-step)

### 2.1 Entry point: application and config

| Class | Purpose | What happens step by step |
|-------|---------|----------------------------|
| **AssignmentServiceApplication** | Spring Boot main class | Runs `SpringApplication.run(...)`. Scans the package, loads all `@Configuration`, `@Component`, `@Service`, etc., and starts the app. No assignment logic here. |
| **RabbitMQConfig** | Queue + JSON conversion | (1) Reads `task.queue` from properties (e.g. `task-queue`). (2) Declares a **Queue** bean with that name so the queue exists in RabbitMQ. (3) Declares a **MessageConverter** that turns incoming JSON into **TaskMessage** (and does not use type headers). So when a message arrives, Spring uses this converter before calling the listener. |
| **ModelTrainerRunner** | Startup: train model once | Implements **ApplicationRunner**. After the app is up, **run()** is called once. It calls **modelService.trainModel()**. If there is enough assignment history in MongoDB, the model trains; otherwise it just returns. So “train model on startup” happens here. |

---

### 2.2 How a task message reaches the service

| Class | Purpose | What happens step by step |
|-------|---------|----------------------------|
| **TaskConsumer** | Listener for task-queue | (1) Annotated with **@RabbitListener(queues = "task-queue")**, so Spring AMQP connects to the queue and waits. (2) When a message is delivered, the configured **MessageConverter** converts the body to **TaskMessage**. (3) Spring calls **receiveTask(TaskMessage task)**. (4) If task is null or has no id, it logs and returns. (5) Otherwise it starts a **virtual thread** and inside that thread calls **assignmentService.assignTask(task)**. (6) Any exception in that thread is logged; it does not crash the listener. So: **one message → one call to assignTask in a background thread**. |

So the **first** class that “does something” with the task content is **TaskConsumer**; the **core logic** is in **AssignmentServiceImpl**.

---

### 2.3 Core assignment logic (orchestration)

| Class | Purpose | What happens step by step |
|-------|---------|----------------------------|
| **AssignmentService** (interface) | Contract | Declares **void assignTask(TaskMessage task)**. No logic. |
| **AssignmentServiceImpl** | Implements assignTask | This is where the “assign task” flow runs. Step by step: **Step 1** – Call **employeeClient.getCandidates(task.getRequiredSkills())** (HTTP GET to employee-service). Get list of employees that have at least one of the required skills. If the list is empty, method returns. **Step 2** – For each candidate: compute **skillMatch** (see **computeSkillMatch** below) and **score = skillMatch / (1 + workload)**. Track the employee with the highest score (`best`). **Step 3** – Call **modelService.predictBestEmployee(bestSkillMatch, bestWorkload, task.getPriority())**. If the returned id is one of the candidates, optionally use that employee as `chosen`; otherwise `chosen` stays the best by score. **Step 4** – Call **employeeClient.incrementWorkload(chosen.getId())** (HTTP PUT to employee-service). **Step 5** – Build an **AssignmentHistory** (taskId, employeeId, skillMatch, workload, priority) and **historyRepository.save(history)** (MongoDB). **Step 6** – Log “Task X assigned to employee Y”. **Step 7** – Call **modelService.trainModel()** so the model is updated with this new assignment. Private **computeSkillMatch(emp, task)** counts how many of the task’s required skills the employee has and divides by total required skills (returns 0.0–1.0). |

So **AssignmentServiceImpl** is the only place that **orchestrates**: HTTP to employee-service (via EmployeeClient), scoring, optional model prediction, saving history, and retraining.

---

### 2.4 Talking to employee-service (HTTP)

| Class | Purpose | What happens step by step |
|-------|---------|----------------------------|
| **EmployeeClient** | HTTP client for employee-service | (1) **getCandidates(List&lt;String&gt; skills)** – Builds URL like `http://localhost:8083/employees/candidates?skills=Java&skills=Spring`, uses **RestTemplate.exchange(..., ParameterizedTypeReference&lt;List&lt;Employee&gt;&gt;)** to GET, returns **List&lt;Employee&gt;** (assignment-service’s **Employee** DTO). (2) **incrementWorkload(String employeeId)** – Builds URL `http://localhost:8083/employees/{id}/workload`, calls **restTemplate.put(url, null)**. No request body. So assignment-service never talks to MongoDB of employee-service; it only uses these two REST calls. |

---

### 2.5 Optional ML (train / predict)

| Class | Purpose | What happens step by step |
|-------|---------|----------------------------|
| **AssignmentModelService** | Train and predict from history | **trainModel()**: (1) **historyRepository.findAll()** – loads all **AssignmentHistory** from MongoDB (collection `assignment_history`). (2) If list is empty or size &lt; 10, returns (no training). (3) Builds a stable mapping employeeId → class index, and arrays: skillMatch, workload, priority, label (class index). (4) Builds a Smile **DataFrame** and **Formula**, then **RandomForest.fit(formula, df)**. (5) Stores the trained model and **employeeClasses** (array of employee ids in order). On any exception (e.g. “Invalid maximum leaves”), catches, logs, and clears model so only scoring is used. **predictBestEmployee(skillMatch, workload, priority)**: (1) If model or employeeClasses is null, returns null. (2) Builds a one-row DataFrame with the three features, calls **model.predict(row)**, gets class index, returns **employeeClasses[index]** (employee id). So the model is trained only on **assignment_history** data (no aggregation, just **findAll**). |

---

### 2.6 Data: entities and DTOs

| Class | Purpose | Used where |
|-------|---------|------------|
| **TaskMessage** (DTO) | Incoming task from queue | Fields: id, description, requiredSkills, priority. Filled by RabbitMQ converter from JSON. Used in **TaskConsumer.receiveTask** and **AssignmentServiceImpl.assignTask**. |
| **Employee** (DTO) | Employee data from HTTP | Fields: id, name, skills, currentWorkload, performanceScore. Used as return type of **EmployeeClient.getCandidates** and inside **AssignmentServiceImpl** for scoring. |
| **AssignmentHistory** (entity) | One row per assignment | Fields: id, taskId, employeeId, skillMatch, workload, priority. **@Document(collection = "assignment_history")**. Saved by **AssignmentServiceImpl** via **AssignmentRepository**. Read by **AssignmentModelService.trainModel()** via **historyRepository.findAll()**. |

---

### 2.7 Persistence (MongoDB)

| Class | Purpose | What happens step by step |
|-------|---------|----------------------------|
| **AssignmentRepository** | MongoDB access for AssignmentHistory | Extends **MongoRepository&lt;AssignmentHistory, String&gt;**. No custom methods. So only **findAll()** and **save()** are used (and the standard **findById** etc. exist but are not used in the flow above). **No custom queries, no aggregation.** |

---

### 2.8 Controller (currently unused)

| Class | Purpose |
|-------|---------|
| **AssignmentController** | Empty **@RestController**. No endpoints. Assignment is triggered only by the queue consumer, not by REST in this service. |

---

## 3. Order of execution (when one message arrives)

1. **RabbitMQ** delivers a message to the listener container.
2. **MessageConverter** (from RabbitMQConfig) converts body → **TaskMessage**.
3. **TaskConsumer.receiveTask(TaskMessage)** is called → starts virtual thread → **assignmentService.assignTask(task)**.
4. **AssignmentServiceImpl.assignTask**:
   - **EmployeeClient.getCandidates** → HTTP → employee-service.
   - Loop: **computeSkillMatch** + score → choose **best**.
   - **AssignmentModelService.predictBestEmployee** (optional) → maybe override **chosen**.
   - **EmployeeClient.incrementWorkload(chosen.getId())** → HTTP → employee-service.
   - New **AssignmentHistory** → **AssignmentRepository.save(history)** → MongoDB.
   - **AssignmentModelService.trainModel()** → **historyRepository.findAll()** → train RandomForest (if enough data).

So the only MongoDB access in assignment-service is:

- **Write:** **AssignmentRepository.save(history)** (single document insert).
- **Read:** **AssignmentRepository.findAll()** in **AssignmentModelService.trainModel()**.

No other repository methods and no aggregation are used.

---

## 4. Where is MongoDB aggregation used?

**In this project, MongoDB aggregation is not used anywhere.**

- **Assignment-service:** Only **MongoRepository** default methods are used: **findAll()** and **save()**. No **@Query**, no **Aggregation**, no **MongoTemplate** with aggregation pipelines.
- **Task-service:** Uses **TaskRepository** with **save()** and **findAll()** only.
- **Employee-service:** Uses **EmployeeRepository** with **save()**, **findAll()**, and **findBySkillsIn(skills)** (derived query, not aggregation).

So: **no aggregation in any of the three services.** If you want to add aggregation later (e.g. “top employees by assignment count” or “average skill match by month”), you would add it in the relevant service (e.g. a new method in **AssignmentRepository** or a service that uses **MongoTemplate** with an aggregation pipeline).

---

## 5. One-paragraph summary

Assignment-service is a **consumer** of the **task-queue**. **TaskConsumer** receives a **TaskMessage**, then **AssignmentServiceImpl** calls **EmployeeClient** to get candidates and increment workload, scores candidates (and optionally uses **AssignmentModelService** to pick one), saves one **AssignmentHistory** per assignment via **AssignmentRepository.save()**, and triggers **trainModel()**, which uses **AssignmentRepository.findAll()** to train a RandomForest. No MongoDB aggregation is used anywhere in the project.
