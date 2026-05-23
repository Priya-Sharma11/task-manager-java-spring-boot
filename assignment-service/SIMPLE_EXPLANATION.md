# Assignment Service – Simple Explanation (Easy to Understand)

This document explains the assignment service in the simplest way possible: what it does, why, and how each part works.

---

## 1. What does this service do? (One sentence)

**When a new task appears in the queue, this service finds the best employee for that task and records “this task was given to this employee”.**

---

## 2. Real-world analogy

- **Task** = a piece of work (e.g. “Fix the login bug”, needs skills: Java, Spring).
- **Employees** = people who can do work (each has skills and current workload).
- **Assignment service** = the “manager” that:
  1. Hears “a new task just arrived” (from the queue).
  2. Asks “who can do this?” (calls employee-service).
  3. Picks the best person (by skills, workload, past assignments, and optionally a small “AI” model).
  4. Records “we gave this task to that person” (saves in MongoDB).

So: **this service = “who should do this task?” + “remember that we gave it to them”.**

---

## 3. What happens step by step (big picture)

**How a task reaches the queue (task-service, Postman-friendly):**

1. `POST /tasks` — saves the task in MongoDB as **PENDING** only (nothing is assigned yet).
2. `POST /tasks/{id}/request-assignment` — publishes that task to **task-queue**. **Task-service** waits until a new row appears in **assignment_history** (same **taskId**), then updates the task in MongoDB to **ASSIGNED** and fills **assignedEmployeeName** / **assignedEmployeeId** — so the HTTP response can show who got the task.

```
1. A message arrives in the queue (task-queue).
   → TaskConsumer receives it.

2. TaskConsumer says: "I got a task. I'll ask AssignmentService to assign it."
   → It calls assignmentService.assignTask(task).

3. AssignmentServiceImpl.assignTask(task) does the real work:
   a) Train/update the small "AI" model (so we can use it if we have enough history).
   b) Ask employee-service: "Give me all employees who have at least one of these skills."
   c) **Pick exactly one path for *who* gets the task (MODEL or SCORING — not both for the final choice):**
      - If the model **is** trained: take the candidate with the **highest skill match** to the task, read their workload and priority, ask the model **once** "who should get this?" If the model’s answer is **one of the candidates**, that person is chosen (**MODEL** path — we **do not** run the full score ranking first).
      - If the model **is not** trained, **or** its answer is not a valid candidate: load from MongoDB how many tasks each employee already had, then **SCORING only** — compute the score for each candidate and pick the **highest score**.
   d) Tell employee-service: "Increase this employee's workload by 1."
   e) Save in MongoDB: "Task X was assigned to Employee Y" (assignment history).
   f) Log **ASSIGNMENT COMPLETE** with **decisionSource=MODEL** or **SCORING** (console).
   g) Train the model again (so next time it knows about this new assignment).
```

So the **only class that contains the “assign task” logic** is **AssignmentServiceImpl**. The others either **receive the message** (TaskConsumer), **call another service** (EmployeeClient), **talk to the database** (AssignmentRepository), or **run the small model** (AssignmentModelService).

---

## 4. Each class in simple words

### 4.1 TaskConsumer

**Role:** Listens to the queue. When a task message comes, it runs the assignment logic.

**In simple words:**  
“I wait for new task messages. When one arrives, I convert it to a TaskMessage and call assignTask. I do this in a background thread so the queue listener can keep accepting more messages.”

**What the code does:**
- `@RabbitListener(queues = "task-queue")` → Spring runs this method whenever a message is in `task-queue`.
- `receiveTask(TaskMessage task)` → The message is already converted to `TaskMessage` (id, description, requiredSkills, priority).
- It starts a thread and inside it calls `assignmentService.assignTask(task)`.
- If something goes wrong, it logs the error.

So: **TaskConsumer = “message from queue → call assignTask”**. No business logic, only “receive and delegate”.

---

### 4.2 AssignmentService (interface) and AssignmentServiceImpl

**Role:** AssignmentService is just the contract (“there is a method assignTask”). All the logic is in **AssignmentServiceImpl**.

**In simple words:**  
“I have one job: given a task, find the best employee and record the assignment. I use: employee-service (to get candidates and update workload), the database (to get past assignment counts and to save the new assignment), and the model (to suggest an employee when it’s trained).”

**What the code does (step by step):**

| Step | What | Why |
|------|------|-----|
| 1 | `modelService.trainModel()` | So the model is up to date (and trained if we have enough history) before we choose. |
| 2 | `employeeClient.getCandidates(task.getRequiredSkills())` | Get list of employees who have at least one of the task’s required skills. |
| 3a | **MODEL path** (only if model is trained): pick the candidate with **highest skillMatch**; call `predictBestEmployee(skillMatch, workload, priority)` once. If the returned id is in the candidate list → **that** employee is `chosen`. | Final decision comes **only** from the tree when it’s valid — no full scoring ranking runs in that case. |
| 3b | **SCORING path** (if model not trained **or** model’s id not in candidates): `getAssignmentStatsByEmployee()`, then for each candidate `score = skillMatch / (1 + workload + pastAssignments)`; **highest score** is `chosen`. | Rule-based fairness when there is no usable model prediction. |
| 4 | `employeeClient.incrementWorkload(chosen.getId())` | Tell employee-service: “add 1 to this employee’s workload.” |
| 5 | Create `AssignmentHistory`, set taskId, employeeId, employeeName, skillMatch, workload, priority; `historyRepository.save(history)` | Save in MongoDB: “we assigned this task to this employee.” |
| 6 | `log.info` **ASSIGNMENT COMPLETE** with `decisionSource` | Console shows **MODEL** vs **SCORING**. |
| 7 | `modelService.trainModel()` | Update the model with this new assignment so the next time it can predict better. |

**Important formulas (in simple words):**

- **Skill match**  
  Task needs skills: [Java, Spring].  
  Employee has skills: [Java, Python].  
  Match = 1 (Java) out of 2 = **0.5**.

- **Score**  
  `score = skillMatch / (1 + workload + pastAssignments)`  
  - Bigger skill match → higher score.  
  - Bigger workload or more past assignments → lower score.  
  So we prefer someone who fits the task and is not overloaded.

So: **AssignmentServiceImpl = the whole “assign task” flow**. It’s the only place that combines: candidates, aggregation, scoring, model, and saving history.

---

### 4.3 EmployeeClient

**Role:** Talks to the employee-service over HTTP. No database, no queue.

**In simple words:**  
“I only do two things: (1) ask employee-service for a list of employees who have certain skills, and (2) tell employee-service to add 1 to an employee’s workload.”

**What the code does:**
- `getCandidates(skills)` → Builds a URL like `http://localhost:8083/employees/candidates?skills=Java&skills=Spring`, sends GET, returns a list of `Employee` (id, name, skills, currentWorkload, etc.).
- `incrementWorkload(employeeId)` → Sends PUT to `http://localhost:8083/employees/{id}/workload` so that service can increase that employee’s workload by 1.

So: **EmployeeClient = HTTP calls to employee-service**. Assignment service does not read employee data from a database; it only uses what employee-service returns.

---

### 4.4 AssignmentModelService

**Role:** A small “AI” that learns from past assignments and suggests an employee when we have enough data.

**In simple words:**  
“I look at all past assignments (who got which task, with what skill match, workload, priority). I train a model. When you ask ‘who do you suggest for this skill match, workload, priority?’, I return an employee id. If we don’t have enough data yet, I return null and the service uses only the score.”

**What the code does:**
- `trainModel()`: Loads all `AssignmentHistory` from MongoDB. If there are at least 10 records, it builds a table (DataFrame) and trains a **DecisionTree** (skillMatch, workload, priority → which employee was chosen). If there are fewer than 10 or training fails, it does nothing (model stays null).
- `predictBestEmployee(skillMatch, workload, priority)`: If the model is trained, it runs the features through the model and returns the suggested employee id; otherwise returns null.

So: **AssignmentModelService = “train a model from history” and “suggest one employee”**. It is used by AssignmentServiceImpl; it does not call HTTP or the queue.

---

### 4.5 AssignmentRepository and MongoDB aggregation

**Role:** Saves and reads assignment history. One method uses **MongoDB aggregation**.

**In simple words:**  
“I save each new assignment as one document. I also have a method that asks MongoDB: ‘group all assignments by employee and tell me, for each employee, how many assignments and what average skill match.’ That’s the aggregation.”

**What the code does:**
- Normal use: `save(history)` (insert one assignment), `findAll()` (used by the model to train).
- **Aggregation:** `getAssignmentStatsByEmployee()` runs a pipeline in MongoDB:
  - **$group** by `employeeId`: count how many assignments, average of `skillMatch`.
  - **$project**: return fields `employeeId`, `assignmentCount`, `avgSkillMatch`.

So: **AssignmentRepository = “save one assignment” and “get stats per employee (aggregation)”**. The aggregation is used in AssignmentServiceImpl to know how many tasks each employee already has (for the score).

---

### 4.6 DTOs and entity (data shapes)

**In simple words:**
- **TaskMessage** – What we receive from the queue: task id, description, required skills, priority.
- **Employee** – What we get from employee-service: id, name, skills, current workload, etc.
- **AssignmentHistory** – What we save in MongoDB for each assignment: taskId, employeeId, skillMatch, workload, priority.
- **EmployeeAssignmentStats** – What we get from the aggregation: employeeId, assignmentCount, avgSkillMatch.

They are just “data containers”; the logic is in the service and repository.

---

### 4.7 RabbitMQConfig and AssignmentController

**RabbitMQConfig:**  
Declares the queue name (from properties) and the converter that turns JSON from the queue into `TaskMessage`. So when a message arrives, Spring already gives us a `TaskMessage` in the listener.

**AssignmentController:**  
- **GET /assignments/stats** — aggregation (assignment count and average skill match per employee).  
- **GET /assignments/history/task/{taskId}** — all assignment rows for one task (see `employeeId` per assignment).

---

## 5. Flow in one picture (who calls whom)

```
Queue (task-queue)
    ↓ message
TaskConsumer.receiveTask(task)
    ↓
AssignmentServiceImpl.assignTask(task)
    ├→ modelService.trainModel()
    ├→ employeeClient.getCandidates(skills)     → HTTP → Employee Service
    ├→ historyRepository.getAssignmentStatsByEmployee()  → MongoDB aggregation
    ├→ for each candidate: compute score (uses aggregation result)
    ├→ modelService.predictBestEmployee(...)
    ├→ employeeClient.incrementWorkload(id)      → HTTP → Employee Service
    ├→ historyRepository.save(history)           → MongoDB insert
    ├→ log (taskId, employeeName, employeeId)    → console
    └→ modelService.trainModel()
```

---

## 6. Summary table (what each class is responsible for)

| Class | Responsibility in one line |
|-------|----------------------------|
| TaskConsumer | Receive message from queue → call assignTask. |
| AssignmentServiceImpl | Run the full flow: get candidates, aggregation, score, model, update workload, save history, retrain. |
| EmployeeClient | HTTP: get candidates, increment workload. |
| AssignmentModelService | Train model from history; suggest employee when trained. |
| AssignmentRepository | Save assignment; aggregation “stats per employee”. |
| RabbitMQConfig | Queue name + JSON → TaskMessage. |
| AssignmentController | GET /assignments/stats; GET /assignments/history/task/{taskId}. |

If you read only one section, read **Section 4.2 (AssignmentServiceImpl)** and **Section 5 (flow picture)**. That’s where the logic and coding of this service live.
