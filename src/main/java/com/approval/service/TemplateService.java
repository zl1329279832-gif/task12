package com.approval.service;

import com.approval.config.BizException;
import com.approval.dto.*;
import com.approval.entity.*;
import com.approval.mapper.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class TemplateService {

    private final ProcessTemplateMapper templateMapper;
    private final TemplateVersionMapper versionMapper;
    private final FormFieldMapper formFieldMapper;
    private final NodeDefinitionMapper nodeDefinitionMapper;
    private final ConditionRuleMapper conditionRuleMapper;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    @Transactional
    public ProcessTemplate createTemplate(TemplateCreateDTO dto) {
        ProcessTemplate existing = templateMapper.selectOne(
                new LambdaQueryWrapper<ProcessTemplate>()
                        .eq(ProcessTemplate::getTemplateKey, dto.getTemplateKey()));
        if (existing != null) {
            throw new BizException("模板标识已存在: " + dto.getTemplateKey());
        }

        ProcessTemplate template = new ProcessTemplate();
        template.setTemplateKey(dto.getTemplateKey());
        template.setName(dto.getName());
        template.setCategory(dto.getCategory());
        template.setDescription(dto.getDescription());
        template.setStatus("DRAFT");
        template.setCurrentVersion(0);
        template.setCreatedAt(LocalDateTime.now());
        template.setUpdatedAt(LocalDateTime.now());
        templateMapper.insert(template);

        auditService.log(null, template.getId(), "CREATE_TEMPLATE",
                "创建流程模板: " + template.getName(), null, null);
        return template;
    }

    @Transactional
    public FormField addFormField(Long templateId, FormFieldDTO dto) {
        checkTemplateExists(templateId);
        FormField field = new FormField();
        field.setTemplateId(templateId);
        field.setFieldKey(dto.getFieldKey());
        field.setFieldName(dto.getFieldName());
        field.setFieldType(dto.getFieldType());
        field.setRequired(dto.getRequired());
        field.setOptions(dto.getOptions());
        field.setDefaultValue(dto.getDefaultValue());
        field.setSortOrder(dto.getSortOrder());
        field.setPlaceholder(dto.getPlaceholder());
        field.setValidationRule(dto.getValidationRule());
        field.setCreatedAt(LocalDateTime.now());
        formFieldMapper.insert(field);
        return field;
    }

    @Transactional
    public NodeDefinition addNodeDefinition(Long templateId, NodeDefinitionDTO dto) {
        checkTemplateExists(templateId);
        NodeDefinition node = new NodeDefinition();
        node.setTemplateId(templateId);
        node.setNodeKey(dto.getNodeKey());
        node.setNodeName(dto.getNodeName());
        node.setNodeType(dto.getNodeType());
        node.setApproveType(dto.getApproveType());
        node.setAssigneeType(dto.getAssigneeType());
        node.setAssigneeValue(dto.getAssigneeValue());
        node.setTimeoutHours(dto.getTimeoutHours());
        node.setSortOrder(dto.getSortOrder());
        node.setNextNodeKey(dto.getNextNodeKey());
        node.setCreatedAt(LocalDateTime.now());
        nodeDefinitionMapper.insert(node);

        if (dto.getConditions() != null) {
            for (ConditionRuleDTO ruleDTO : dto.getConditions()) {
                ConditionRule rule = new ConditionRule();
                rule.setNodeId(node.getId());
                rule.setTemplateId(templateId);
                rule.setRuleName(ruleDTO.getRuleName());
                rule.setFieldKey(ruleDTO.getFieldKey());
                rule.setRuleOperator(ruleDTO.getOperator());
                rule.setRuleValue(ruleDTO.getValue());
                rule.setTargetNodeKey(ruleDTO.getTargetNodeKey());
                rule.setPriority(ruleDTO.getPriority());
                rule.setCreatedAt(LocalDateTime.now());
                conditionRuleMapper.insert(rule);
            }
        }
        return node;
    }

    @Transactional
    public TemplateVersion publishVersion(Long templateId, Long publishedBy) {
        ProcessTemplate template = checkTemplateExists(templateId);

        List<FormField> fields = formFieldMapper.selectList(
                new LambdaQueryWrapper<FormField>()
                        .eq(FormField::getTemplateId, templateId)
                        .orderByAsc(FormField::getSortOrder));

        List<NodeDefinition> nodes = nodeDefinitionMapper.selectList(
                new LambdaQueryWrapper<NodeDefinition>()
                        .eq(NodeDefinition::getTemplateId, templateId)
                        .orderByAsc(NodeDefinition::getSortOrder));

        if (nodes.isEmpty()) {
            throw new BizException("流程节点不能为空");
        }

        // 附带条件规则快照
        for (NodeDefinition node : nodes) {
            if ("CONDITION".equals(node.getNodeType())) {
                List<ConditionRule> rules = conditionRuleMapper.selectList(
                        new LambdaQueryWrapper<ConditionRule>()
                                .eq(ConditionRule::getNodeId, node.getId()));
                // 将规则序列化到 assigneeValue 字段（在快照中）临时方案
                // 实际快照在 nodeSchema JSON 中完整保存
            }
        }

        try {
            int newVersion = template.getCurrentVersion() + 1;
            TemplateVersion version = new TemplateVersion();
            version.setTemplateId(templateId);
            version.setVersion(newVersion);
            version.setFormSchema(objectMapper.writeValueAsString(fields));

            // 构建完整的节点快照（含条件规则）
            List<NodeSnapshot> nodeSnapshots = nodes.stream().map(n -> {
                NodeSnapshot snap = new NodeSnapshot();
                snap.setNodeKey(n.getNodeKey());
                snap.setNodeName(n.getNodeName());
                snap.setNodeType(n.getNodeType());
                snap.setApproveType(n.getApproveType());
                snap.setAssigneeType(n.getAssigneeType());
                snap.setAssigneeValue(n.getAssigneeValue());
                snap.setTimeoutHours(n.getTimeoutHours());
                snap.setSortOrder(n.getSortOrder());
                snap.setNextNodeKey(n.getNextNodeKey());
                if ("CONDITION".equals(n.getNodeType())) {
                    snap.setConditionRules(conditionRuleMapper.selectList(
                            new LambdaQueryWrapper<ConditionRule>()
                                    .eq(ConditionRule::getNodeId, n.getId())
                                    .orderByAsc(ConditionRule::getPriority)));
                }
                return snap;
            }).toList();

            version.setNodeSchema(objectMapper.writeValueAsString(nodeSnapshots));
            version.setPublishedAt(LocalDateTime.now());
            version.setPublishedBy(publishedBy);
            version.setCreatedAt(LocalDateTime.now());
            versionMapper.insert(version);

            template.setCurrentVersion(newVersion);
            template.setStatus("PUBLISHED");
            template.setUpdatedAt(LocalDateTime.now());
            templateMapper.updateById(template);

            auditService.log(null, templateId, "PUBLISH_VERSION",
                    "发布版本 v" + newVersion, publishedBy, null);
            return version;
        } catch (JsonProcessingException e) {
            throw new BizException("序列化模板快照失败");
        }
    }

    public ProcessTemplate getByKey(String templateKey) {
        ProcessTemplate template = templateMapper.selectOne(
                new LambdaQueryWrapper<ProcessTemplate>()
                        .eq(ProcessTemplate::getTemplateKey, templateKey));
        if (template == null) {
            throw new BizException("模板不存在: " + templateKey);
        }
        return template;
    }

    public TemplateVersion getLatestVersion(Long templateId) {
        ProcessTemplate template = checkTemplateExists(templateId);
        if (template.getCurrentVersion() == 0) {
            throw new BizException("模板尚未发布");
        }
        return versionMapper.selectOne(
                new LambdaQueryWrapper<TemplateVersion>()
                        .eq(TemplateVersion::getTemplateId, templateId)
                        .eq(TemplateVersion::getVersion, template.getCurrentVersion()));
    }

    public List<FormField> getFormFields(Long templateId) {
        return formFieldMapper.selectList(
                new LambdaQueryWrapper<FormField>()
                        .eq(FormField::getTemplateId, templateId)
                        .orderByAsc(FormField::getSortOrder));
    }

    public List<NodeDefinition> getNodeDefinitions(Long templateId) {
        return nodeDefinitionMapper.selectList(
                new LambdaQueryWrapper<NodeDefinition>()
                        .eq(NodeDefinition::getTemplateId, templateId)
                        .orderByAsc(NodeDefinition::getSortOrder));
    }

    private ProcessTemplate checkTemplateExists(Long templateId) {
        ProcessTemplate template = templateMapper.selectById(templateId);
        if (template == null) {
            throw new BizException("模板不存在, id=" + templateId);
        }
        return template;
    }

    @lombok.Data
    public static class NodeSnapshot {
        private String nodeKey;
        private String nodeName;
        private String nodeType;
        private String approveType;
        private String assigneeType;
        private String assigneeValue;
        private Integer timeoutHours;
        private Integer sortOrder;
        private String nextNodeKey;
        private List<ConditionRule> conditionRules;
    }
}
