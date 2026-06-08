package com.approval.service;

import com.approval.entity.ConditionRule;
import com.approval.enums.ConditionOperator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class ConditionService {

    public String evaluate(List<ConditionRule> rules, Map<String, Object> formData) {
        List<ConditionRule> sorted = rules.stream()
                .sorted(Comparator.comparingInt(ConditionRule::getPriority))
                .toList();

        for (ConditionRule rule : sorted) {
            Object fieldValue = formData.get(rule.getFieldKey());
            if (fieldValue == null) {
                continue;
            }
            if (matches(fieldValue, rule.getRuleOperator(), rule.getRuleValue())) {
                log.info("条件命中: field={}, operator={}, value={}, target={}",
                        rule.getFieldKey(), rule.getRuleOperator(), rule.getRuleValue(), rule.getTargetNodeKey());
                return rule.getTargetNodeKey();
            }
        }
        return null;
    }

    private boolean matches(Object fieldValue, String operator, String ruleValue) {
        ConditionOperator op = ConditionOperator.valueOf(operator);
        return switch (op) {
            case EQ -> String.valueOf(fieldValue).equals(ruleValue);
            case NEQ -> !String.valueOf(fieldValue).equals(ruleValue);
            case GT -> compareTo(fieldValue, ruleValue) > 0;
            case GTE -> compareTo(fieldValue, ruleValue) >= 0;
            case LT -> compareTo(fieldValue, ruleValue) < 0;
            case LTE -> compareTo(fieldValue, ruleValue) <= 0;
            case IN -> {
                List<String> values = Arrays.asList(ruleValue.split(","));
                yield values.contains(String.valueOf(fieldValue));
            }
            case CONTAINS -> String.valueOf(fieldValue).contains(ruleValue);
        };
    }

    private int compareTo(Object fieldValue, String ruleValue) {
        try {
            BigDecimal a = new BigDecimal(String.valueOf(fieldValue));
            BigDecimal b = new BigDecimal(ruleValue);
            return a.compareTo(b);
        } catch (NumberFormatException e) {
            return String.valueOf(fieldValue).compareTo(ruleValue);
        }
    }
}
