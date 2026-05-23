# Task Manager – End-to-End Flow and Architecture

This document describes how the three microservices (task-service, employee-service, assignment-service) work together: how they are connected, what each class does, and the full flow from creating a task to assigning it to an employee.

---

## 1. High-Level Picture

```
  ┌─────────────────┐         RabbitMQ          ┌─────────────────────┐
  │  TASK-SERVICE   │  ──── task-queue ────────► │ ASSIGNMENT-SERVICE   │
  │  (port 8080)    │   (task-exchange/routing)  │ (port 8082)          │
  └────────┬────────┘                            └──────────┬──────────┘
           │                                                 │
           │ MongoDB                                         │ HTTP (RestTemplate)
           │ (tasks)                                         │
           ▼                                                 ▼
  ┌─────────────────┐                            ┌─────────────────────┐
  │    MongoDB      │                            │ EMPLOYEE-SERVICE     │
  │  smart_task DB  │◄───────────────────────────│ (port 8083)          │
  └─────────────────┘   MongoDB (employees)      └─────────────────────┘
       ▲                 + REST calls
       │
       │ MongoDB (assignment_history)
       │
       └────────────────────────────────────────  ASSIGNMENT-SERVICE
```

**Connections:**

| From              | To                | How                    | Purpose |
|-------------------|-------------------|------------------------|--------|
| Task-Service      | RabbitMQ          | Publish message        | Notify that a new task was created |
| Assignment-Service| RabbitMQ          | Consume from queue     | Receive new-task events |
| Assignment-Service| Employee-Service  | HTTP REST              | Get candidates, increment workload |
| All three         | MongoDB           | Spring Data repositories | Persist tasks, employees, assignment history |

---

## 2. End-to-End Flow (What Happens When You Create a Task)

1. **User** sends `POST /tasks` with a task body (description, requiredSkills, priority) to **task-service** (8080).

2. **Task-Service**
   - Saves the task in MongoDB (collection `tasks`), sets status to `PENDING`.
   - Builds a **TaskMessage** (id, description, requiredSkills, priority).
   - Publishes that message to RabbitMQ **exchange** `task-exchange` with **routing key** `task-routing`.
   - Returns the saved task to the user.

3. **RabbitMQ**
   - The **queue** `task-queue` is bound to `task-exchange` with routing key `task-routing`.
   - So the message lands in `task-queue`.

4. **Assignment-Service**
   - Listens on `task-queue`. When a message arrives:
     - Deserializes the JSON body to **TaskMessage**.
     - Starts a **virtual thread** and calls **AssignmentService.assignTask(task)**.

5. **AssignmentService.assignTask(task)**
   - Calls **Employee-Service** `GET /employees/candidates?skills=Java&skills=Spring` (via **EmployeeClient**).
   - **Employee-Service** returns employees whose **skills** list contains at least one of the requested skills (MongoDB `findBySkillsIn`).
   - For each candidate, assignment-service computes:
     - **skillMatch** = (number of task skills the employee has) / (total task skills).
     - **score** = skillMatch / (1 + currentWorkload).
   - Picks the candidate with the **highest score**.
   - Calls **Employee-Service** `PUT /employees/{id}/workload` to increment that employee’s workload (via **EmployeeClient**).
   - Creates an **AssignmentHistory** record (taskId, employeeId, skillMatch, workload, priority) and saves it in MongoDB (collection `assignment_history`).

So in one sentence: **Task-service persists the task and publishes a message; assignment-service consumes it, asks employee-service for candidates and workload, picks the best employee, updates workload, and records the assignment in MongoDB.**

---

## 3. Task-Service (Port 8080)

**Role:** Create and list tasks; persist them; notify the rest of the system when a task is created.

### Classes and Meaning

| Class / File | Meaning |
|--------------|--------|
| **TaskController** | REST API. `POST /tasks` → create task, `GET /tasks` → list all. Receives `Task` in body, returns `Task`. |
| **TaskService** (interface) | Contract: createTask, getAllTasks. |
| **TaskServiceImpl** | 1) Sets status to PENDING, saves **Task** via **TaskRepository** (MongoDB). 2) Builds **TaskMessage** from saved task and sends it to RabbitMQ (exchange `task-exchange`, routing key `task-routing`). 3) Returns saved task. |
| **Task** (entity) | Domain model: id, description, requiredSkills, status, assignedEmployeeId, priority. Stored in MongoDB collection `tasks`. |
| **TaskMessage** (DTO) | Lightweight copy for the queue: id, description, requiredSkills, priority (no status/assignedEmployeeId). Used so assignment-service doesn’t depend on task-service’s entity. |
| **TaskRepository** | Spring Data Mongo `MongoRepository<Task, String>`. Save and findAll. |
| **RabbitMQConfig** | Registers **MessageConverter** as **Jackson2JsonMessageConverter** so **TaskMessage** is sent as JSON. |

**Database:** MongoDB, database `smart_task`, collection `tasks`.

**Outbound:** Publishes to RabbitMQ (exchange `task-exchange`, routing key `task-routing`). The queue is declared and bound in **assignment-service**.

---

## 4. Employee-Service (Port 8083)

**Role:** Manage employees (CRUD-style) and support assignment: list employees, find candidates by skills, and update workload.

### Classes and Meaning

| Class / File | Meaning |
|--------------|--------|
| **EmployeeController** | REST API. `POST /employees` create, `GET /employees` list all, `GET /employees/candidates?skills=...` candidates by skills, `PUT /employees/{id}/workload` increment workload. |
| **EmployeeService** (interface) | Contract: createEmployee, getAllEmployees, getCandidates(skills), updateWorkload(employeeId). |
| **EmployeeServiceImpl** | create/save and findAll via **EmployeeRepository**. getCandidates → **findBySkillsIn(skills)**. updateWorkload → load employee by id, increment currentWorkload, save. |
| **Employee** (entity) | Domain model: id, name, skills (list of strings), currentWorkload, performanceScore. Stored in MongoDB collection `employees`. |
| **EmployeeRepository** | `MongoRepository<Employee, String>` + **findBySkillsIn(List<String> skills)** to find employees that have at least one of the given skills. |

**Database:** MongoDB, database `smart_task`, collection `employees`.

**Inbound:** Only REST. Called by **assignment-service** (EmployeeClient).

---

## 5. Assignment-Service (Port 8082)

**Role:** React to new tasks (from the queue), decide which employee to assign, call employee-service, and record assignment history. Optional: use a model (AssignmentModelService) for smarter prediction.

### Classes and Meaning

| Class / File | Meaning |
|--------------|--------|
| **TaskConsumer** | Listens to RabbitMQ queue **task-queue**. Receives raw **Message**, deserializes body to **TaskMessage** (to avoid producer’s type/class on consumer). Starts a virtual thread and calls **AssignmentService.assignTask(task)**. Logs errors. |
| **AssignmentService** (interface) | Contract: **assignTask(TaskMessage task)**. |
| **AssignmentServiceImpl** | 1) **EmployeeClient.getCandidates(task.getRequiredSkills())** → list of candidates. 2) For each candidate: compute skillMatch and score = skillMatch / (1 + workload). 3) Choose employee with max score. 4) **EmployeeClient.incrementWorkload(best.getId())**. 5) Build **AssignmentHistory** (taskId, employeeId, skillMatch, workload, priority) and save via **AssignmentRepository**. Can be extended to use **AssignmentModelService.predictBestEmployee(...)** instead of simple scoring. |
| **EmployeeClient** | HTTP client (RestTemplate). **getCandidates(skills)** → `GET http://localhost:8083/employees/candidates?skills=...`. **incrementWorkload(employeeId)** → `PUT http://localhost:8083/employees/{id}/workload`. Uses local DTOs **Employee** (in dto package), not employee-service’s entity. |
| **AssignmentModelService** | Optional ML: **trainModel()** trains a RandomForest on **AssignmentHistory** (skillMatch, workload, priority → employeeId). **predictBestEmployee(skillMatch, workload, priority)** returns predicted employee id or null. If used, AssignmentServiceImpl could call it instead of (or in addition to) simple scoring. |
| **AssignmentHistory** (entity) | One record per assignment decision: taskId, employeeId, skillMatch, workload, priority. Stored in MongoDB collection `assignment_history`. Used for history and for training the model. |
| **TaskMessage** (DTO) | Same shape as in task-service: id, description, requiredSkills, priority. Used when consuming from the queue. |
| **Employee** (DTO) | Copy of employee fields (id, name, skills, currentWorkload, performanceScore) for JSON from employee-service. |
| **AssignmentRepository** | `MongoRepository<AssignmentHistory, String>`. |
| **RabbitMQConfig** | Declares **queue** `task-queue`, **exchange** `task-exchange` (Direct), **binding** from queue to exchange with routing key `task-routing`. Registers **Jackson2JsonMessageConverter** as **MessageConverter**. |

**Database:** MongoDB, database `smart_task`, collection `assignment_history`.

**Inbound:** RabbitMQ (consumes from `task-queue`).  
**Outbound:** HTTP to employee-service (candidates + workload).

---

## 6. How the Services Are Connected

- **Task-Service → Assignment-Service:** Asynchronous via **RabbitMQ**. Task-service publishes; assignment-service consumes. No direct HTTP.
- **Assignment-Service → Employee-Service:** Synchronous **HTTP** (RestTemplate) to fixed base URL `http://localhost:8083`.
- **All three → MongoDB:** Each service has its own (or shared) collections in the same DB `smart_task`: tasks, employees, assignment_history. No service talks to another service’s database.

So: **task-service** and **assignment-service** are connected by the **queue**; **assignment-service** and **employee-service** are connected by **REST**.

---

## 7. Summary Table

| Service             | Port | Exposes (API / Queue)                    | Calls / Consumes                          | MongoDB Collections      |
|---------------------|------|----------------------------------------|-------------------------------------------|--------------------------|
| task-service        | 8080 | POST/GET /tasks, publish to RabbitMQ  | –                                         | tasks                    |
| employee-service    | 8083 | POST/GET /employees, GET candidates, PUT workload | –                                  | employees                |
| assignment-service  | 8082 | –                                      | Consumes task-queue; GET/PUT employee-service | assignment_history  |

---

## 8. Run Order and Prerequisites

1. **MongoDB** and **RabbitMQ** running.
2. Start **employee-service** (8083) – assignment-service will call it.
3. Start **task-service** (8080) – will publish to RabbitMQ.
4. Start **assignment-service** (8082) – will declare queue/binding and consume.

Then: create a task (e.g. `POST /tasks` with description, requiredSkills, priority) → task is saved and a message is published → assignment-service receives it, gets candidates from employee-service, picks one, increments workload, and saves an **AssignmentHistory** record.
