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

    @Test
    void testStringNumericValues_GT() {
        // 表单值从DB读取为字符串，但仍应正确进行数值比较
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", "10000"); // 字符串"10000"

        String condition = "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}";
        assertTrue(evaluator.evaluate(condition, formData),
                "字符串'10000'应识别为数值10000，大于5000");

        formData.put("amount", "3000");
        assertFalse(evaluator.evaluate(condition, formData),
                "字符串'3000'应识别为数值3000，不大于5000");
    }

    @Test
    void testStringNumericValues_LargeNumber() {
        // 关键测试：字符串"10000" vs "5000"
        // 字典序："10000" < "5000"（因为'1' < '5'）
        // 数值序：10000 > 5000
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", "10000");

        String conditionGT = "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}";
        assertTrue(evaluator.evaluate(conditionGT, formData),
                "数值10000应大于5000（非字典序比较）");

        String conditionLT = "{\"field\":\"amount\",\"operator\":\"LT\",\"value\":\"5000\"}";
        assertFalse(evaluator.evaluate(conditionLT, formData),
                "数值10000不应小于5000");
    }

    @Test
    void testMixedNumberAndString() {
        // 一边是Number，一边是String
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 8000); // Number类型

        String condition = "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}";
        assertTrue(evaluator.evaluate(condition, formData));
    }

    @Test
    void testNonNumericString_FallsBackToStringCompare() {
        // 非数字字符串应回退到字符串比较
        Map<String, Object> formData = new HashMap<>();
        formData.put("status", "ACTIVE");

        String condition = "{\"field\":\"status\",\"operator\":\"EQ\",\"value\":\"ACTIVE\"}";
        assertTrue(evaluator.evaluate(condition, formData));

        condition = "{\"field\":\"status\",\"operator\":\"NEQ\",\"value\":\"INACTIVE\"}";
        assertTrue(evaluator.evaluate(condition, formData));
    }

    // ========== Boolean 类型测试 ==========

    @Test
    void testBooleanCondition_EQ() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("urgent", true);

        String condition = "{\"field\":\"urgent\",\"operator\":\"EQ\",\"value\":\"true\"}";
        assertTrue(evaluator.evaluate(condition, formData),
                "Boolean true 应与字符串 'true' 匹配");

        formData.put("urgent", false);
        assertFalse(evaluator.evaluate(condition, formData));
    }

    @Test
    void testBooleanCondition_StringBoolean() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("urgent", "yes");

        String condition = "{\"field\":\"urgent\",\"operator\":\"EQ\",\"value\":\"true\"}";
        assertTrue(evaluator.evaluate(condition, formData),
                "'yes' 应被识别为 Boolean true");

        formData.put("urgent", "no");
        assertFalse(evaluator.evaluate(condition, formData),
                "'no' 应被识别为 Boolean false");
    }

    // ========== Date 类型测试 ==========

    @Test
    void testDateCondition_GT() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("applyDate", "2024-06-15");

        String condition = "{\"field\":\"applyDate\",\"operator\":\"GT\",\"value\":\"2024-06-01\"}";
        assertTrue(evaluator.evaluate(condition, formData),
                "2024-06-15 应大于 2024-06-01");

        formData.put("applyDate", "2024-05-20");
        assertFalse(evaluator.evaluate(condition, formData),
                "2024-05-20 不应大于 2024-06-01");
    }

    // ========== IN/NOT_IN 数值比较测试 ==========

    @Test
    void testIN_NumericValues() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 5000);

        String condition = "{\"field\":\"amount\",\"operator\":\"IN\",\"value\":[\"3000\",\"5000\",\"10000\"]}";
        assertTrue(evaluator.evaluate(condition, formData),
                "数值 5000 应在包含 '5000' 的数组中被找到");

        formData.put("amount", 7000);
        assertFalse(evaluator.evaluate(condition, formData),
                "数值 7000 不应在数组中");
    }

    @Test
    void testIN_NumericValues_DoubleVsInt() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 5000.0);

        String condition = "{\"field\":\"amount\",\"operator\":\"IN\",\"value\":[\"3000\",\"5000\",\"10000\"]}";
        assertTrue(evaluator.evaluate(condition, formData),
                "数值 5000.0 应与数组中的 '5000' 匹配（数值比较）");
    }

    // ========== evaluateWithDetail 错误定位测试 ==========

    @Test
    void testEvaluateWithDetail_FieldNotFound() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("other", 1000);

        String condition = "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}";
        ConditionEvaluator.EvaluationResult result = evaluator.evaluateWithDetail(condition, formData);

        assertFalse(result.isMatched());
        assertEquals("amount", result.getFailureField());
        assertEquals("GT", result.getFailureOperator());
        assertNotNull(result.getFailureReason());
        assertTrue(result.getFailureReason().contains("不存在"));
    }

    @Test
    void testEvaluateWithDetail_ConditionNotMatched() {
        Map<String, Object> formData = new HashMap<>();
        formData.put("amount", 3000);

        String condition = "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}";
        ConditionEvaluator.EvaluationResult result = evaluator.evaluateWithDetail(condition, formData);

        assertFalse(result.isMatched());
        assertEquals("amount", result.getFailureField());
        assertEquals("GT", result.getFailureOperator());
        assertEquals(3000, result.getFailureFieldValue());
        assertEquals("5000", result.getFailureCondValue());
    }
}
