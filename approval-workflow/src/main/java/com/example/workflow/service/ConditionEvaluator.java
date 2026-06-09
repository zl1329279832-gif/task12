package com.example.workflow.service;

import com.example.workflow.enums.ConditionOperator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

/**
 * 条件评估器
 * 根据表单数据评估条件分支
 */
@Slf4j
@Component
public class ConditionEvaluator {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final List<DateTimeFormatter> DATE_FORMATTERS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    );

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

    /**
     * 带详细错误定位的条件评估
     */
    public EvaluationResult evaluateWithDetail(String conditionJson, Map<String, Object> formData) {
        if (conditionJson == null || conditionJson.trim().isEmpty()) {
            return EvaluationResult.builder().matched(true).build();
        }

        try {
            JsonNode condition = objectMapper.readTree(conditionJson);
            return evaluateNodeWithDetail(condition, formData);
        } catch (Exception e) {
            log.error("条件评估失败: {}", conditionJson, e);
            return EvaluationResult.builder()
                    .matched(false)
                    .failureReason("条件JSON解析失败: " + e.getMessage())
                    .build();
        }
    }

    private EvaluationResult evaluateNodeWithDetail(JsonNode condition, Map<String, Object> formData) {
        if (condition.has("logic")) {
            String logic = condition.get("logic").asText();
            JsonNode conditions = condition.get("conditions");

            if ("AND".equals(logic)) {
                for (JsonNode sub : conditions) {
                    EvaluationResult result = evaluateNodeWithDetail(sub, formData);
                    if (!result.isMatched()) {
                        return result;
                    }
                }
                return EvaluationResult.builder().matched(true).build();
            } else if ("OR".equals(logic)) {
                EvaluationResult lastFailure = null;
                for (JsonNode sub : conditions) {
                    EvaluationResult result = evaluateNodeWithDetail(sub, formData);
                    if (result.isMatched()) {
                        return result;
                    }
                    lastFailure = result;
                }
                return lastFailure != null ? lastFailure :
                        EvaluationResult.builder().matched(false).failureReason("OR条件组为空").build();
            }
        }

        String field = condition.get("field").asText();
        String operator = condition.get("operator").asText();
        JsonNode valueNode = condition.get("value");

        Object fieldValue = formData.get(field);
        if (fieldValue == null) {
            return EvaluationResult.builder()
                    .matched(false)
                    .failureReason("表单字段不存在或值为null")
                    .failureField(field)
                    .failureOperator(operator)
                    .failureCondValue(valueNode != null ? valueNode.asText() : null)
                    .build();
        }

        boolean result = compare(fieldValue, operator, valueNode);
        if (!result) {
            return EvaluationResult.builder()
                    .matched(false)
                    .failureReason("条件不匹配")
                    .failureField(field)
                    .failureOperator(operator)
                    .failureFieldValue(fieldValue)
                    .failureCondValue(valueNode != null ? valueNode.asText() : null)
                    .build();
        }
        return EvaluationResult.builder().matched(true).build();
    }

    private boolean compare(Object fieldValue, String operator, JsonNode valueNode) {
        ConditionOperator op = ConditionOperator.valueOf(operator);

        // 1. 尝试数值比较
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
                case IN -> valueNode.isArray() && containsNumeric(valueNode, fieldNum);
                case NOT_IN -> !valueNode.isArray() || !containsNumeric(valueNode, fieldNum);
            };
        }
        // 数值 IN/NOT_IN：字段值为数值但条件值是数组（condNum 为 null）
        if (fieldNum != null && valueNode.isArray() && (op == ConditionOperator.IN || op == ConditionOperator.NOT_IN)) {
            boolean found = containsNumeric(valueNode, fieldNum);
            return op == ConditionOperator.IN ? found : !found;
        }

        // 2. Boolean 类型比较
        Boolean fieldBool = toBoolean(fieldValue);
        Boolean condBool = toBoolean(valueNode.asText());
        if (fieldBool != null && condBool != null) {
            return switch (op) {
                case EQ -> fieldBool.equals(condBool);
                case NEQ -> !fieldBool.equals(condBool);
                default -> false;
            };
        }

        // 3. 日期类型比较
        LocalDate fieldDate = toLocalDate(fieldValue);
        LocalDate condDate = toLocalDate(valueNode.asText());
        if (fieldDate != null && condDate != null) {
            return switch (op) {
                case GT -> fieldDate.isAfter(condDate);
                case GTE -> !fieldDate.isBefore(condDate);
                case LT -> fieldDate.isBefore(condDate);
                case LTE -> !fieldDate.isAfter(condDate);
                case EQ -> fieldDate.isEqual(condDate);
                case NEQ -> !fieldDate.isEqual(condDate);
                default -> false;
            };
        }

        // 4. 字符串比较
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

    /**
     * 数值类型的 IN 比较
     */
    private boolean containsNumeric(JsonNode arrayNode, BigDecimal target) {
        for (JsonNode item : arrayNode) {
            BigDecimal itemNum = toBigDecimal(item.asText());
            if (itemNum != null && itemNum.compareTo(target) == 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * 尝试将值转换为Boolean
     */
    private Boolean toBoolean(Object value) {
        if (value == null) return null;
        if (value instanceof Boolean) return (Boolean) value;
        String str = value.toString().trim().toLowerCase();
        if ("true".equals(str) || "1".equals(str) || "yes".equals(str)) return true;
        if ("false".equals(str) || "0".equals(str) || "no".equals(str)) return false;
        return null;
    }

    /**
     * 尝试将值解析为日期
     */
    private LocalDate toLocalDate(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDate) return (LocalDate) value;
        if (value instanceof LocalDateTime) return ((LocalDateTime) value).toLocalDate();
        String str = value.toString().trim();
        for (DateTimeFormatter fmt : DATE_FORMATTERS) {
            try {
                return LocalDate.parse(str.length() > 10 ? str.substring(0, 10) : str, fmt);
            } catch (DateTimeParseException e) {
                // 继续尝试下一个格式
            }
        }
        return null;
    }

    /**
     * 条件评估结果（带详细错误定位信息）
     */
    @Data
    @Builder
    public static class EvaluationResult {
        private boolean matched;
        private String failureReason;
        private String failureField;
        private String failureOperator;
        private Object failureFieldValue;
        private Object failureCondValue;
    }
}
