# Task Manager Project – Step-by-Step Easy Explanation

This document explains the whole project in simple steps: what each service does, what each class does, and what happens when you create a task.

---

## Part 1: What Is This Project?

You have **three small services** that work together:

1. **Task Service** – Creates and stores tasks. When a task is created, it also sends a message to a queue.
2. **Employee Service** – Stores employees (name, skills, workload). It can list employees and find “candidates” by skills.
3. **Assignment Service** – Listens to the queue. When a new task message arrives, it finds the best employee for that task and records “who was assigned”.

**In one sentence:** You create a task → Task Service saves it and puts a message in RabbitMQ → Assignment Service reads the message, asks Employee Service for matching employees, picks the best one, and saves the assignment.

---

## Part 2: How Are the Three Services Connected?

```
  YOU (Postman/Browser)
        │
        │  POST /tasks  (create task)
        ▼
  ┌─────────────────────┐
  │   TASK SERVICE      │  ←── Saves task in MongoDB
  │   (port 8080)       │  ←── Sends message to RabbitMQ queue "task-queue"
  └─────────────────────┘
        │
        │  Message goes to queue "task-queue"
        ▼
  ┌─────────────────────┐       HTTP (RestTemplate)
  │ ASSIGNMENT SERVICE  │ ──────────────────────────►  ┌─────────────────────┐
  │   (port 8082)       │   GET /employees/candidates  │ EMPLOYEE SERVICE    │
  │                     │   PUT /employees/{id}/workload│   (port 8083)       │
  └─────────────────────┘                              └─────────────────────┘
        │
        │  Saves assignment in MongoDB (assignment_history)
        ▼
  MongoDB (smart_task DB)
```

- **Task Service → Assignment Service:** via **RabbitMQ** (message queue). No direct HTTP.
- **Assignment Service → Employee Service:** via **HTTP** (RestTemplate).
- **All three:** use **MongoDB** (same database `smart_task`, different collections).

---

## Part 3: Step-by-Step – What Happens When You Create a Task?

### Step 1: You send a request

- You call: **POST** `http://localhost:8080/tasks`
- Body (JSON): `{ "description": "Fix login bug", "requiredSkills": ["Java", "Spring"], "priority": 2 }`

### Step 2: Task Service receives it

- **TaskController** gets the request and calls `taskService.createTask(task)`.
- **TaskServiceImpl**:
  1. Sets task status to `"PENDING"`.
  2. Saves the task in MongoDB (collection `tasks`) using **TaskRepository**.
  3. Builds a **TaskMessage** (id, description, requiredSkills, priority) from the saved task.
  4. Calls **MessageSender.sendMessageUsingDirectMessaging(taskQueue, message)** → the message is sent to the RabbitMQ queue named **task-queue**.
  5. Returns the saved task to you.

So after this step: task is in the DB, and a message is in the queue.

### Step 3: Assignment Service gets the message

- **TaskConsumer** is listening to the queue `"task-queue"`.
- When a new message appears, RabbitMQ delivers it. Spring converts the JSON to a **TaskMessage** and calls `receiveTask(TaskMessage task)`.
- **TaskConsumer** starts a background thread and calls **AssignmentService.assignTask(task)**.

So the “assign task” logic runs asynchronously and does not block the Task Service.

### Step 4: Assignment Service finds the best employee

- **AssignmentServiceImpl.assignTask(task)** does the following:

  1. **Ask Employee Service for candidates**  
     Calls **EmployeeClient.getCandidates(task.getRequiredSkills())**  
     → HTTP GET `http://localhost:8083/employees/candidates?skills=Java&skills=Spring`  
     → Gets a list of employees who have at least one of those skills.

  2. **Score each candidate**  
     For each employee:  
     - **Skill match** = (number of task skills the employee has) / (total task skills).  
     - **Score** = skill match / (1 + current workload).  
     The employee with the **highest score** is the “best” by this rule.

  3. **Optional: use ML model**  
     If **AssignmentModelService** has a trained model, it can predict an employee. If that employee is in the candidates list, assignment may pick that one; otherwise it uses the best by score above.

  4. **Update workload**  
     Calls **EmployeeClient.incrementWorkload(chosen.getId())**  
     → HTTP PUT `http://localhost:8083/employees/{id}/workload`  
     → Employee Service increases that employee’s workload by 1.

  5. **Save assignment history**  
     Creates an **AssignmentHistory** (taskId, employeeId, skillMatch, workload, priority) and saves it in MongoDB (collection `assignment_history`) using **AssignmentRepository**.

  6. **Retrain model**  
     Calls **modelService.trainModel()** so the next time the model can do a better prediction (if there is enough history).

So after this step: one employee is chosen, their workload is updated, and the assignment is stored.

### Step 5: (Optional) Employee Service updates workload

- **EmployeeController** receives PUT `/employees/{id}/workload`.
- **EmployeeServiceImpl.updateWorkload(id)** loads the employee, adds 1 to `currentWorkload`, and saves.

---

## Part 4: Each Service and Each Class – Simple Explanation

### A. Task Service (port 8080)

| Class / File | What it does |
|--------------|--------------|
| **TaskController** | REST API. **POST /tasks** → create task (body = Task). **GET /tasks** → list all tasks. Delegates to TaskService. |
| **TaskService** (interface) | Contract: `createTask(Task)`, `getAllTasks()`. |
| **TaskServiceImpl** | Implements the logic: set PENDING, save task in DB, build TaskMessage, send message to queue via MessageSender, return saved task. Also implements getAllTasks() using repository. |
| **Task** (entity) | Java class for a task: id, description, requiredSkills, status, assignedEmployeeId, priority. Maps to MongoDB collection `tasks`. |
| **TaskMessage** (DTO) | Lighter object for the queue: id, description, requiredSkills, priority (no status/assignedEmployeeId). |
| **TaskRepository** | Spring Data MongoDB interface. `save()`, `findAll()`. |
| **MessageSender** | Helper that sends an object to a RabbitMQ queue. `sendMessageUsingDirectMessaging(Queue, data)` uses the queue name as routing key (direct messaging). |
| **RabbitMQConfig** | Defines the **task-queue** bean (name from `task.queue` in properties) and the **MessageConverter** that converts TaskMessage to JSON when sending. |

**application.properties:** app name, port 8080, MongoDB URI, RabbitMQ host/port, and `task.queue=task-queue`.

---

### B. Employee Service (port 8083)

| Class / File | What it does |
|--------------|--------------|
| **EmployeeController** | REST API. **POST /employees** → create employee. **GET /employees** → list all. **GET /employees/candidates?skills=...** → list employees who have any of the given skills. **PUT /employees/{id}/workload** → increment that employee’s workload by 1. |
| **EmployeeService** (interface) | Contract: createEmployee, getAllEmployees, getCandidates(skills), updateWorkload(employeeId). |
| **EmployeeServiceImpl** | Uses **EmployeeRepository**: save, findAll, **findBySkillsIn(skills)** for candidates, and load-by-id → increment workload → save for updateWorkload. |
| **Employee** (entity) | Java class: id, name, skills (list), currentWorkload, performanceScore. Maps to MongoDB collection `employees`. |
| **EmployeeRepository** | MongoRepository + **findBySkillsIn(List<String> skills)** to find employees with at least one of those skills. |

**application.properties:** app name, port 8083, MongoDB URI.

---

### C. Assignment Service (port 8082)

| Class / File | What it does |
|--------------|--------------|
| **TaskConsumer** | Listens to RabbitMQ queue **task-queue**. When a message arrives, it receives a **TaskMessage**. Starts a virtual thread and calls **AssignmentService.assignTask(task)**. Logs errors if assignment fails. |
| **AssignmentService** (interface) | Contract: `assignTask(TaskMessage task)`. |
| **AssignmentServiceImpl** | Implements assignTask: (1) get candidates from EmployeeClient, (2) score each, (3) optionally use AssignmentModelService to pick one, (4) call EmployeeClient to increment workload, (5) save AssignmentHistory, (6) call modelService.trainModel(). Uses **computeSkillMatch** to compute skill match for scoring. |
| **EmployeeClient** | HTTP client (RestTemplate). **getCandidates(skills)** → GET `http://localhost:8083/employees/candidates?skills=...`. **incrementWorkload(employeeId)** → PUT `http://localhost:8083/employees/{id}/workload`. Uses DTO **Employee** (same fields as employee-service’s entity for JSON). |
| **AssignmentModelService** | Optional ML: **trainModel()** trains a RandomForest on assignment history (if enough data). **predictBestEmployee(skillMatch, workload, priority)** returns predicted employee id or null. If null or not enough data, assignment uses only scoring. |
| **AssignmentHistory** (entity) | One record per assignment: taskId, employeeId, skillMatch, workload, priority. Stored in MongoDB collection `assignment_history`. |
| **TaskMessage** (DTO) | Same shape as in task-service: id, description, requiredSkills, priority. Used when receiving from the queue. |
| **AssignmentRepository** | MongoRepository for AssignmentHistory. |
| **RabbitMQConfig** | Defines the **task-queue** bean (name from `task.queue`) and **MessageConverter** that converts incoming JSON to TaskMessage. |
| **ModelTrainerRunner** | Runs after application startup and calls **modelService.trainModel()** so the model is trained if there is existing history. |

**application.properties:** app name, port 8082, MongoDB URI, RabbitMQ settings, and `task.queue=task-queue`.

---

## Part 5: Data Flow Summary

| Step | Who | What |
|------|-----|------|
| 1 | You | POST /tasks with task body |
| 2 | TaskController | Calls taskService.createTask(task) |
| 3 | TaskServiceImpl | Saves task in MongoDB, builds TaskMessage, sends it to queue via MessageSender |
| 4 | RabbitMQ | Holds message in queue "task-queue" |
| 5 | TaskConsumer | Receives message, calls assignmentService.assignTask(task) in background |
| 6 | AssignmentServiceImpl | Calls EmployeeClient.getCandidates(skills) |
| 7 | EmployeeClient | HTTP GET to employee-service → list of candidates |
| 8 | AssignmentServiceImpl | Scores candidates, picks best (or uses model), calls EmployeeClient.incrementWorkload(id) |
| 9 | EmployeeClient | HTTP PUT to employee-service → workload incremented |
| 10 | AssignmentServiceImpl | Saves AssignmentHistory in MongoDB, calls modelService.trainModel() |

---

## Part 6: Run Order

1. Start **MongoDB** and **RabbitMQ**.
2. Start **Employee Service** (8083).
3. Start **Task Service** (8080).
4. Start **Assignment Service** (8082).

Then create a task (e.g. POST /tasks). You should see the task saved, a message in the queue, and assignment-service logs showing task received and assigned to an employee (and assignment history in MongoDB).

---

That’s the whole project in a step-by-step, easy explanation. If you want more detail on any one class or step, say which part (e.g. “TaskServiceImpl” or “Step 4”) and we can go deeper.
