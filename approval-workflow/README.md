# 企业审批流与动态表单后端系统

基于 Spring Boot 3 + MyBatis Plus 的企业级审批流引擎，支持动态表单、条件分支、会签/或签、转交、撤回、驳回到指定节点、超时提醒等企业审批场景。

---

## 一、技术栈

| 技术 | 版本 | 说明 |
|------|------|------|
| Java | 17 | LTS 版本 |
| Spring Boot | 3.2.0 | Web + Redis + AOP |
| MyBatis Plus | 3.5.5 | ORM + 分页 |
| MySQL | 8.0+ | 主数据库 |
| Redis | 6.x | 缓存 + 分布式锁 |
| H2 | - | 测试内存数据库 |

---

## 二、核心功能

### 2.1 动态表单
- 管理员可配置任意字段类型（文本、数字、日期、下拉、文件、人员选择、金额等）
- 表单配置以 JSON 存储在模板中，每个版本独立快照
- 字段值以 EAV（Entity-Attribute-Value）模型存储，灵活扩展

### 2.2 流程模板管理
- 模板 → 版本管理，发布即创建新版本
- **版本冻结**：流程实例发起时冻结当时的模板版本，后续模板修改不影响旧单据
- 支持草稿、已发布、已停用三种状态

### 2.3 审批模式
| 模式 | 说明 |
|------|------|
| 或签（OR_SIGN） | 多人审批，一人通过即流转到下一节点 |
| 会签（COUNTERSIGN） | 多人审批，需全部通过才流转 |
| 依次审批（SEQUENTIAL） | 按顺序依次审批 |

### 2.4 条件分支
- 基于表单字段值的条件判断（支持数字比较、字符串匹配、IN/NOT_IN）
- 支持 AND/OR 复合条件嵌套
- 条件边带优先级，按优先级顺序评估，首个满足条件的分支被选中

### 2.5 审批人来源
| 类型 | 说明 |
|------|------|
| ROLE | 指定角色的所有用户 |
| DEPT_HEAD | 发起人所在部门负责人 |
| SUPERIOR | 发起人的直属上级 |
| SPECIFIED | 指定的用户ID列表 |
| FORM_FIELD | 从表单字段中读取审批人 |

### 2.6 操作类型
| 操作 | 说明 |
|------|------|
| 提交（SUBMIT） | 发起人提交表单，启动流程 |
| 通过（APPROVE） | 审批人同意，流转到下一节点 |
| 驳回（REJECT） | 审批人拒绝，可驳回到指定节点 |
| 转交（DELEGATE） | 将任务转交给其他人处理 |
| 撤回（WITHDRAW） | 发起人撤回已提交的流程 |
| 取消（CANCEL） | 管理员取消流程 |

---

## 三、数据模型

```
┌─────────────┐     1:N     ┌────────────────────┐
│ wf_template │────────────▶│ wf_template_version│
│  流程模板    │             │  模板版本（快照）    │
└─────┬───────┘             └────────────────────┘
      │ 1:N
      ▼
┌──────────────┐   1:N   ┌──────────┐
│ wf_instance  │────────▶│ wf_task  │
│  流程实例     │         │ 审批任务  │
└──────┬───────┘         └────┬─────┘
       │ 1:N                  │ 1:N
       ▼                      ▼
┌─────────────┐    ┌──────────────────────┐
│ wf_form_data│    │ wf_approval_comment  │
│  表单数据    │    │  审批意见             │
└─────────────┘    └──────────────────────┘

┌──────────────┐    ┌──────────────┐
│ wf_attachment│    │ wf_audit_log │
│  附件引用     │    │  审计日志     │
└──────────────┘    └──────────────┘
```

### 核心表说明

| 表名 | 说明 |
|------|------|
| `wf_template` | 流程模板，存储模板基本信息和当前版本号 |
| `wf_template_version` | 模板版本，每次发布创建新版本，包含流程定义JSON和表单配置快照 |
| `wf_instance` | 流程实例，发起时冻结模板版本ID，存储实例状态和表单数据快照 |
| `wf_task` | 审批任务，每个审批人的每个节点生成一条任务记录 |
| `wf_form_data` | 表单数据，EAV模型存储每个实例的字段值 |
| `wf_approval_comment` | 审批意见，记录每次操作的详细内容 |
| `wf_attachment` | 附件引用，支持表单附件和审批意见附件 |
| `wf_audit_log` | 审计日志，记录所有操作的时间、人员、参数和结果 |

---

## 四、采购申请示例

### 4.1 业务规则
- 采购金额 **≤ 5000元**：只需主管审批
- 采购金额 **> 5000元**：需要主管审批 + 财务审批

### 4.2 流程定义JSON

```json
{
  "nodes": [
    {"id": "start", "name": "开始", "type": "START"},
    {
      "id": "manager",
      "name": "主管审批",
      "type": "APPROVAL",
      "approvalType": "OR_SIGN",
      "approver": {"type": "SUPERIOR", "value": ""}
    },
    {
      "id": "finance",
      "name": "财务审批",
      "type": "APPROVAL",
      "approvalType": "OR_SIGN",
      "approver": {"type": "ROLE", "value": "FINANCE_MANAGER"}
    },
    {"id": "end", "name": "结束", "type": "END"}
  ],
  "edges": [
    {"source": "start", "target": "manager"},
    {
      "source": "manager",
      "target": "finance",
      "condition": "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}",
      "priority": 1
    },
    {"source": "manager", "target": "end", "priority": 2},
    {"source": "finance", "target": "end", "priority": 1}
  ]
}
```

### 4.3 流程图

```
                    ┌──────────────┐
                    │   开始节点    │
                    └──────┬───────┘
                           │
                    ┌──────▼───────┐
                    │  主管审批     │
                    │ (发起人上级)  │
                    └──────┬───────┘
                           │
                    ┌──────▼───────┐
                    │ 金额 > 5000? │
                    └──┬───────┬───┘
                  Yes  │       │ No
              ┌────────▼──┐    │
              │ 财务审批   │    │
              │(FINANCE_MGR)│   │
              └─────┬─────┘    │
                    │          │
              ┌─────▼──────────▼──┐
              │      结束节点      │
              └────────────────────┘
```

### 4.4 API 调用示例

```bash
# 1. 保存模板
POST /api/templates
{
  "templateCode": "PURCHASE_REQ",
  "templateName": "采购申请流程",
  "processDefinition": "<上面的JSON>",
  "formConfig": "{\"fields\":[{\"code\":\"amount\",\"name\":\"采购金额\",\"type\":\"AMOUNT\",\"required\":true}]}"
}

# 2. 发布模板
POST /api/templates/{templateId}/publish

# 3. 发起采购申请（金额3000，只走主管）
POST /api/workflow/start
{
  "templateCode": "PURCHASE_REQ",
  "title": "采购申请-笔记本电脑-3000元",
  "initiatorId": 1,
  "initiatorDeptId": 2,
  "formDataList": [
    {"fieldCode": "amount", "fieldName": "采购金额", "fieldType": "AMOUNT", "fieldValue": "3000"}
  ]
}

# 4. 主管审批通过
POST /api/workflow/approve
{
  "taskId": 1,
  "approverId": 2,
  "actionType": "APPROVE",
  "comment": "同意采购"
}

# 5. 发起采购申请（金额8000，走主管+财务）
POST /api/workflow/start
{
  "templateCode": "PURCHASE_REQ",
  "title": "采购申请-服务器-8000元",
  "initiatorId": 1,
  "initiatorDeptId": 2,
  "formDataList": [
    {"fieldCode": "amount", "fieldName": "采购金额", "fieldType": "AMOUNT", "fieldValue": "8000"}
  ]
}
```

---

## 五、API 接口文档

### 5.1 模板管理

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/templates` | 保存模板（草稿） |
| POST | `/api/templates/{id}/publish` | 发布模板 |
| POST | `/api/templates/{id}/disable` | 停用模板 |
| GET | `/api/templates?pageNum=1&pageSize=10&keyword=` | 模板列表 |
| GET | `/api/templates/{id}` | 模板详情 |
| GET | `/api/templates/{id}/versions` | 版本列表 |
| GET | `/api/templates/versions/{id}` | 版本详情 |

### 5.2 工作流操作

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/workflow/start` | 发起流程 |
| POST | `/api/workflow/approve` | 审批操作 |
| GET | `/api/workflow/instances/{id}` | 实例详情 |
| GET | `/api/workflow/todo?userId=1` | 我的待办 |
| GET | `/api/workflow/initiated?userId=1` | 我发起的 |
| GET | `/api/workflow/approved?userId=1` | 我审批过的 |

### 5.3 统一响应格式

```json
{
  "code": 200,
  "message": "success",
  "data": {},
  "timestamp": "2026-06-08 12:00:00"
}
```

---

## 六、流程定义JSON格式

### 6.1 节点（nodes）

```json
{
  "id": "节点唯一标识",
  "name": "节点名称",
  "type": "START | APPROVAL | END",
  "approvalType": "OR_SIGN | COUNTERSIGN | SEQUENTIAL",
  "approver": {
    "type": "ROLE | DEPT_HEAD | SUPERIOR | SPECIFIED | FORM_FIELD",
    "value": "角色名 | 用户ID | 表单字段名"
  }
}
```

### 6.2 连线（edges）

```json
{
  "source": "源节点ID",
  "target": "目标节点ID",
  "condition": "条件JSON（可选）",
  "priority": 1  // 优先级，数字越小优先级越高
}
```

### 6.3 条件表达式

```json
// 单一条件
{"field": "amount", "operator": "GT", "value": "5000"}

// 复合条件
{
  "logic": "AND",
  "conditions": [
    {"field": "amount", "operator": "GT", "value": "5000"},
    {"field": "type", "operator": "EQ", "value": "PURCHASE"}
  ]
}
```

**支持的操作符**：`GT`(>), `GTE`(>=), `LT`(<), `LTE`(<=), `EQ`(==), `NEQ`(!=), `IN`, `NOT_IN`

---

## 七、快速启动

### 7.1 环境准备
- JDK 17+
- MySQL 8.0+
- Redis 6.x+
- Maven 3.8+

### 7.2 初始化数据库
```bash
mysql -u root -p < src/main/resources/schema.sql
```

### 7.3 配置
修改 `src/main/resources/application.yml` 中的数据库和Redis连接信息。

### 7.4 编译运行
```bash
mvn clean package -DskipTests
java -jar target/approval-workflow-1.0.0-SNAPSHOT.jar
```

### 7.5 运行测试
```bash
mvn test
```

---

## 八、项目结构

```
approval-workflow/
├── pom.xml
├── src/main/java/com/example/workflow/
│   ├── ApprovalWorkflowApplication.java      # 启动类
│   ├── config/
│   │   ├── MybatisPlusConfig.java            # MyBatis Plus 配置
│   │   └── RedisConfig.java                  # Redis 配置
│   ├── domain/entity/
│   │   ├── BaseEntity.java                   # 基础实体
│   │   ├── WfTemplate.java                   # 流程模板
│   │   ├── WfTemplateVersion.java            # 模板版本
│   │   ├── WfInstance.java                   # 流程实例
│   │   ├── WfTask.java                       # 审批任务
│   │   ├── WfFormData.java                   # 表单数据
│   │   ├── WfApprovalComment.java            # 审批意见
│   │   ├── WfAttachment.java                 # 附件引用
│   │   └── WfAuditLog.java                   # 审计日志
│   ├── enums/
│   │   ├── TemplateStatus.java               # 模板状态
│   │   ├── InstanceStatus.java               # 实例状态
│   │   ├── TaskStatus.java                   # 任务状态
│   │   ├── ApprovalType.java                 # 审批类型
│   │   ├── ApproverType.java                 # 审批人类型
│   │   ├── ActionType.java                   # 操作类型
│   │   ├── ConditionOperator.java            # 条件操作符
│   │   └── FieldType.java                    # 字段类型
│   ├── mapper/                               # MyBatis Plus Mapper
│   ├── dto/
│   │   ├── request/
│   │   │   ├── SaveTemplateRequest.java      # 保存模板请求
│   │   │   ├── StartProcessRequest.java      # 发起流程请求
│   │   │   └── ApproveRequest.java           # 审批请求
│   │   └── response/
│   │       ├── ApiResult.java                # 统一响应
│   │       └── InstanceDetail.java           # 实例详情
│   ├── service/
│   │   ├── ConditionEvaluator.java           # 条件评估器
│   │   ├── ApproverResolver.java             # 审批人解析器
│   │   └── impl/
│   │       ├── WorkflowEngineServiceImpl.java # 流程引擎核心
│   │       ├── TemplateServiceImpl.java      # 模板管理
│   │       └── WorkflowQueryServiceImpl.java # 流程查询
│   ├── controller/
│   │   ├── TemplateController.java           # 模板接口
│   │   └── WorkflowController.java           # 流程接口
│   └── exception/
│       ├── BusinessException.java            # 业务异常
│       └── GlobalExceptionHandler.java       # 全局异常处理
├── src/main/resources/
│   ├── application.yml                       # 应用配置
│   └── schema.sql                            # 建表脚本
├── src/test/java/com/example/workflow/
│   ├── ConditionEvaluatorTest.java           # 条件评估器测试
│   └── WorkflowEngineTest.java               # 流程引擎集成测试
└── src/test/resources/
    ├── application.yml                       # 测试配置
    └── schema-h2.sql                         # H2测试建表脚本
```

---

## 九、设计要点

### 9.1 版本冻结机制
```
发起流程时：
  1. 读取模板当前已发布版本ID
  2. 将版本ID写入 wf_instance.template_version_id
  3. 后续所有流转逻辑都从冻结的版本读取流程定义
  4. 模板修改/发布新版本 → 旧实例不受影响
```

### 9.2 条件评估流程
```
当前节点完成 →
  查找所有出边 →
  按 priority 排序 →
  依次评估 condition →
  首个满足条件的边 →
  流转到 target 节点
```

### 9.3 事务保障
- 所有写操作（发起、审批、驳回、转交、撤回）都在 `@Transactional` 内
- 异常自动回滚，确保数据一致性
- 测试覆盖了异常回滚场景

---

## 十、测试覆盖

| 测试类 | 测试场景 |
|--------|----------|
| `ConditionEvaluatorTest` | 单条件、复合条件、嵌套条件、缺失字段、无效JSON |
| `WorkflowEngineTest` | 采购金额<5000(只走主管)、>5000(主管+财务)、驳回、转交、撤回、异常回滚、版本冻结 |

---

## 十一、扩展建议

1. **对接企业用户中心**：替换 `sys_user` / `sys_dept` 为实际的企业组织架构
2. **消息通知**：审批任务创建时发送钉钉/企业微信通知
3. **超时提醒**：已有 `timeout_time` 字段，可结合定时任务检查并发送提醒
4. **流程监控大盘**：基于 `wf_audit_log` 和 `wf_instance` 构建运营看板
5. **并行网关**：扩展流程定义支持并行分支（fork/join）
6. **子流程**：支持嵌套子流程调用
