package com.example.workflow.service;

import com.example.workflow.enums.ConditionOperator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 条件评估器
 * 根据表单数据评估条件分支
 */
@Slf4j
@Component
public class ConditionEvaluator {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 评估条件是否满足
     * @param conditionJson 条件JSON
     * @param formData 表单数据
     * @return 是否满足条件
     */
    public boolean evaluate(String conditionJson, Map<String, Object> formData) {
        if (conditionJson == null || conditionJson.trim().isEmpty()) {
            return true; // 无条件默认通过
        }

        try {
            JsonNode condition = objectMapper.readTree(conditionJson);
            return evaluateNode(condition, formData);
        } catch (Exception e) {
            log.error("条件评估失败: {}", conditionJson, e);
            return false;
        }
    }

    private boolean evaluateNode(JsonNode condition, Map<String, Object> formData) {
        // 复合条件：AND / OR
        if (condition.has("logic")) {
            String logic = condition.get("logic").asText();
            JsonNode conditions = condition.get("conditions");

            if ("AND".equals(logic)) {
                for (JsonNode subCondition : conditions) {
                    if (!evaluateNode(subCondition, formData)) {
                        return false;
                    }
                }
                return true;
            } else if ("OR".equals(logic)) {
                for (JsonNode subCondition : conditions) {
                    if (evaluateNode(subCondition, formData)) {
                        return true;
                    }
                }
                return false;
            }
        }

        // 单一条件
        String field = condition.get("field").asText();
        String operator = condition.get("operator").asText();
        JsonNode valueNode = condition.get("value");

        Object fieldValue = formData.get(field);
        if (fieldValue == null) {
            log.warn("表单字段不存在: {}", field);
            return false;
        }

        return compare(fieldValue, operator, valueNode);
    }

    private boolean compare(Object fieldValue, String operator, JsonNode valueNode) {
        ConditionOperator op = ConditionOperator.valueOf(operator);

        // 尝试将字段值解析为数字（处理数据库中存储为字符串的数字值）
        BigDecimal fieldNum = toBigDecimal(fieldValue);
        BigDecimal condNum = toBigDecimal(valueNode.asText());

        if (fieldNum != null && condNum != null) {
            return switch (op) {
                case GT -> fieldNum.compareTo(condNum) > 0;
                case GTE -> fieldNum.compareTo(condNum) >= 0;
                case LT -> fieldNum.compareTo(condNum) < 0;
                case LTE -> fieldNum.compareTo(condNum) <= 0;
                case EQ -> fieldNum.compareTo(condNum) == 0;
                case NEQ -> fieldNum.compareTo(condNum) != 0;
                default -> false;
            };
        }

        // 字符串比较
        String fieldStr = fieldValue.toString();
        String condStr = valueNode.asText();

        return switch (op) {
            case EQ -> fieldStr.equals(condStr);
            case NEQ -> !fieldStr.equals(condStr);
            case IN -> {
                if (valueNode.isArray()) {
                    boolean found = false;
                    for (JsonNode item : valueNode) {
                        if (fieldStr.equals(item.asText())) {
                            found = true;
                            break;
                        }
                    }
                    yield found;
                }
                yield false;
            }
            case NOT_IN -> {
                if (valueNode.isArray()) {
                    boolean found = false;
                    for (JsonNode item : valueNode) {
                        if (fieldStr.equals(item.asText())) {
                            found = true;
                            break;
                        }
                    }
                    yield !found;
                }
                yield true;
            }
            default -> false;
        };
    }

    /**
     * 尝试将值转换为BigDecimal，转换失败返回null
     */
    private BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return new BigDecimal(value.toString());
        }
        if (value instanceof String) {
            try {
                return new BigDecimal((String) value);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
