# Enterprise Approval Workflow System

Enterprise approval workflow and dynamic form backend system built with Java 17, Spring Boot 3.2, MyBatis Plus, MySQL, and Redis.

## Architecture

```
Controller Layer          REST API endpoints
     |
Service Layer             Core business logic
  |       |       |
Template  Engine  Condition    Timeout   Audit
Service   Service Service     Service   Service
     |
Mapper Layer              MyBatis Plus data access
     |
MySQL + Redis             Persistent storage + cache
```

## Data Model

| Table | Description |
|---|---|
| `wf_process_template` | Process template definitions (purchase, expense, contract, etc.) |
| `wf_template_version` | Template versions with frozen form/node JSON snapshots |
| `wf_form_field` | Dynamic form field definitions (design-time) |
| `wf_node_definition` | Process node definitions (design-time) |
| `wf_condition_rule` | Conditional branch rules |
| `wf_process_instance` | Running process instances with frozen version reference |
| `wf_task` | Approval tasks assigned to specific users |
| `wf_approval_comment` | Approval comments/opinions log |
| `wf_attachment` | File attachment references |
| `wf_audit_log` | Full audit trail |

### Version Freeze

When a process instance is started, it references a specific `template_version_id`. The version contains JSON snapshots of the form schema and node definitions at publish time. Subsequent template modifications do not affect running instances.

## Supported Features

- **Dynamic Forms**: Admin configures form fields (TEXT, NUMBER, DATE, SELECT, FILE, TEXTAREA) per template
- **Conditional Branching**: Route to different nodes based on form field values (supports EQ, NEQ, GT, GTE, LT, LTE, IN, CONTAINS)
- **Countersign**: All assignees must approve before advancing
- **Or-sign**: Any single approval advances the process, cancelling remaining tasks
- **Transfer**: Reassign a task to another user
- **Withdraw**: Initiator can cancel before any approval is handled
- **Reject**: Reject and terminate, or reject to a specific earlier node for re-approval
- **Timeout Reminders**: Scheduled check for overdue tasks with Redis dedup
- **Assignee Sources**: ROLE, DEPT_HEAD, SUPERIOR, SPECIFIED_USER
- **Audit Log**: Full operation history

## API Reference

### Template Management

| Method | Path | Description |
|---|---|---|
| POST | `/api/template` | Create template |
| POST | `/api/template/{id}/field` | Add form field |
| POST | `/api/template/{id}/node` | Add node definition (with optional condition rules) |
| POST | `/api/template/{id}/publish` | Publish new version |
| GET | `/api/template/key/{key}` | Get template by key |
| GET | `/api/template/{id}/fields` | List form fields |
| GET | `/api/template/{id}/nodes` | List node definitions |
| GET | `/api/template/{id}/version/latest` | Get latest published version |

### Process Operations

| Method | Path | Description |
|---|---|---|
| POST | `/api/process/start` | Start a new process instance |
| POST | `/api/process/approve` | Approve a task |
| POST | `/api/process/reject` | Reject (optionally to a specific node) |
| POST | `/api/process/transfer` | Transfer task to another user |
| POST | `/api/process/withdraw` | Initiator withdraws the process |
| GET | `/api/process/{id}` | Get process instance details |
| GET | `/api/process/{id}/tasks` | List tasks for an instance |
| GET | `/api/process/{id}/comments` | List approval comments |
| GET | `/api/process/pending?assigneeId=` | List pending tasks for a user |
| GET | `/api/process/overdue` | List overdue tasks |

### Audit Log

| Method | Path | Description |
|---|---|---|
| GET | `/api/audit/instance/{id}` | Audit logs for an instance |
| GET | `/api/audit/template/{id}` | Audit logs for a template |

## Purchase Request Example

The test suite demonstrates a complete purchase approval flow:

```
START --> CONDITION(amount) --[> 5000]--> Manager Approval --> Finance Approval --> END
                           --[<= 5000]--> Manager Approval --> END
```

### Setup Steps

1. Create template with key `PURCHASE`
2. Add form fields: `title` (TEXT), `amount` (NUMBER), `reason` (TEXTAREA)
3. Define nodes: START -> amount_check (CONDITION) -> manager_low / manager_high -> finance -> END
4. Add condition rules on `amount_check`: `amount > 5000` routes to `manager_high`, `amount <= 5000` routes to `manager_low`
5. Publish template

### Start Process (amount = 3000, manager-only path)

```json
POST /api/process/start
{
  "templateKey": "PURCHASE",
  "title": "Office supplies purchase",
  "initiatorId": 1,
  "initiatorName": "Zhang San",
  "deptId": 10,
  "formData": {
    "title": "Office supplies",
    "amount": 3000,
    "reason": "Department needs"
  }
}
```

Result: Task created for manager (user 100) at `manager_low` node. Manager approves -> process completes.

### Start Process (amount = 8000, manager + finance path)

Same request with `"amount": 8000`. Task created at `manager_high` node. After manager approves, task created at `finance` node for finance user (200). After finance approves -> process completes.

## Test Coverage

13 tests covering:

| Test | Description |
|---|---|
| `testLowAmountApproval` | Amount 3000: manager-only path, approve to completion |
| `testHighAmountApproval` | Amount 8000: manager + finance path, both approve |
| `testBoundaryAmount` | Amount 5000: boundary routes to manager-only |
| `testReject` | Manager rejects, process terminates |
| `testRejectToNode` | Finance rejects back to manager node for re-review |
| `testWithdraw` | Initiator withdraws before any approval |
| `testTransfer` | Manager transfers task to deputy |
| `testUnauthorizedApproval` | Non-assignee cannot approve |
| `testDuplicateApproval` | Already-handled task cannot be re-approved |
| `testUnauthorizedWithdraw` | Non-initiator cannot withdraw |
| `testWithdrawAfterApproval` | Cannot withdraw after process finishes |
| `testUnpublishedTemplate` | Cannot start process from unpublished template |
| `testVersionFreeze` | Template changes don't affect running instances |

## Getting Started

### Prerequisites

- Java 17+
- Maven 3.8+
- MySQL 8.0+
- Redis 6+

### Setup

1. Create MySQL database:
```sql
CREATE DATABASE approval_system DEFAULT CHARACTER SET utf8mb4;
```

2. Execute the schema:
```bash
mysql -u root -p approval_system < src/main/resources/db/schema.sql
```

3. Update `src/main/resources/application.yml` with your database and Redis connection settings.

4. Build and run:
```bash
mvn clean package -DskipTests
java -jar target/approval-system-1.0.0.jar
```

### Run Tests

Tests use H2 in-memory database and mocked Redis, no external dependencies required:

```bash
mvn test
```
