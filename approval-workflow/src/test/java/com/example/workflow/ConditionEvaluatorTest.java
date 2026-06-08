package com.example.workflow;

import com.example.workflow.service.ConditionEvaluator;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 条件评估器测试
 */
class ConditionEvaluatorTest {

    private final ConditionEvaluator evaluator = new ConditionEvaluator();

    @Test
    void testNullCondition() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 1000);

        assertTrue(evaluator.evaluate(null, formData));
        assertTrue(evaluator.evaluate("", formData));
    }

    @Test
    void testSingleCondition_GT() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 6000);

        String condition = "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}";
        assertTrue(evaluator.evaluate(condition, formData));

        formData.put("amount", 4000);
        assertFalse(evaluator.evaluate(condition, formData));

        formData.put("amount", 5000);
        assertFalse(evaluator.evaluate(condition, formData));
    }

    @Test
    void testSingleCondition_GTE() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 5000);

        String condition = "{\"field\":\"amount\",\"operator\":\"GTE\",\"value\":\"5000\"}";
        assertTrue(evaluator.evaluate(condition, formData));
    }

    @Test
    void testSingleCondition_LT() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 3000);

        String condition = "{\"field\":\"amount\",\"operator\":\"LT\",\"value\":\"5000\"}";
        assertTrue(evaluator.evaluate(condition, formData));
    }

    @Test
    void testSingleCondition_EQ() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("type", "PURCHASE");

        String condition = "{\"field\":\"type\",\"operator\":\"EQ\",\"value\":\"PURCHASE\"}";
        assertTrue(evaluator.evaluate(condition, formData));

        formData.put("type", "REIMBURSE");
        assertFalse(evaluator.evaluate(condition, formData));
    }

    @Test
    void testSingleCondition_IN() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("dept", "技术部");

        String condition = "{\"field\":\"dept\",\"operator\":\"IN\",\"value\":[\"技术部\",\"财务部\"]}";
        assertTrue(evaluator.evaluate(condition, formData));

        formData.put("dept", "市场部");
        assertFalse(evaluator.evaluate(condition, formData));
    }

    @Test
    void testAndCondition() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 6000);
        formData.put("type", "PURCHASE");

        String condition = "{\"logic\":\"AND\",\"conditions\":[" +
                "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}," +
                "{\"field\":\"type\",\"operator\":\"EQ\",\"value\":\"PURCHASE\"}" +
                "]}";
        assertTrue(evaluator.evaluate(condition, formData));

        formData.put("type", "REIMBURSE");
        assertFalse(evaluator.evaluate(condition, formData));
    }

    @Test
    void testOrCondition() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 6000);
        formData.put("type", "REIMBURSE");

        String condition = "{\"logic\":\"OR\",\"conditions\":[" +
                "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}," +
                "{\"field\":\"type\",\"operator\":\"EQ\",\"value\":\"PURCHASE\"}" +
                "]}";
        assertTrue(evaluator.evaluate(condition, formData));

        formData.put("amount", 3000);
        assertFalse(evaluator.evaluate(condition, formData));
    }

    @Test
    void testComplexNestedCondition() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 8000);
        formData.put("type", "PURCHASE");
        formData.put("urgent", "YES");

        String condition = "{\"logic\":\"AND\",\"conditions\":[" +
                "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}," +
                "{\"logic\":\"OR\",\"conditions\":[" +
                "{\"field\":\"type\",\"operator\":\"EQ\",\"value\":\"PURCHASE\"}," +
                "{\"field\":\"urgent\",\"operator\":\"EQ\",\"value\":\"YES\"}" +
                "]}" +
                "]}";
        assertTrue(evaluator.evaluate(condition, formData));
    }

    @Test
    void testMissingField() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("other", 1000);

        String condition = "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}";
        assertFalse(evaluator.evaluate(condition, formData));
    }

    @Test
    void testInvalidJson() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 6000);

        String condition = "invalid json";
        assertFalse(evaluator.evaluate(condition, formData));
    }
}
