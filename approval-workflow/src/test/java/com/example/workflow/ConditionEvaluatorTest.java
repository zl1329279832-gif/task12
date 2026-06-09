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

    @Test
    void testInCondition_NumericArray() {
        // IN条件与数值型字符串数组
        Map<String, Object> formData = new HashMap<>();
        formData.put("deptId", "2");

        String condition = "{\"field\":\"deptId\",\"operator\":\"IN\",\"value\":[\"1\",\"2\",\"3\"]}";
        assertTrue(evaluator.evaluate(condition, formData),
                "deptId=2应在[1,2,3]中匹配到");

        formData.put("deptId", "5");
        assertFalse(evaluator.evaluate(condition, formData),
                "deptId=5不应在[1,2,3]中");
    }

    @Test
    void testNotInCondition() {
        // NOT_IN条件
        Map<String, Object> formData = new HashMap<>();
        formData.put("status", "CANCELLED");

        String condition = "{\"field\":\"status\",\"operator\":\"NOT_IN\",\"value\":[\"CANCELLED\",\"TERMINATED\"]}";
        assertFalse(evaluator.evaluate(condition, formData),
                "status=CANCELLED在排除列表中，NOT_IN应为false");

        formData.put("status", "RUNNING");
        assertTrue(evaluator.evaluate(condition, formData),
                "status=RUNNING不在排除列表中，NOT_IN应为true");
    }

    @Test
    void testBooleanValue_EQ() {
        // Boolean类型字段值
        Map<String, Object> formData = new HashMap<>();
        formData.put("urgent", true);

        String condition = "{\"field\":\"urgent\",\"operator\":\"EQ\",\"value\":\"true\"}";
        assertTrue(evaluator.evaluate(condition, formData),
                "Boolean true应与字符串'true'匹配");

        formData.put("urgent", false);
        assertFalse(evaluator.evaluate(condition, formData),
                "Boolean false不应与字符串'true'匹配");
    }

    @Test
    void testInCondition_EmptyArray() {
        // IN条件与空数组
        Map<String, Object> formData = new HashMap<>();
        formData.put("status", "ACTIVE");

        String condition = "{\"field\":\"status\",\"operator\":\"IN\",\"value\":[]}";
        assertFalse(evaluator.evaluate(condition, formData),
                "空数组中无匹配项，IN应为false");
    }
}
