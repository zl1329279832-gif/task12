package com.approval.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.Map;

@Data
public class ProcessStartDTO {
    @NotBlank(message = "模板标识不能为空")
    private String templateKey;
    @NotBlank(message = "标题不能为空")
    private String title;
    @NotNull(message = "发起人ID不能为空")
    private Long initiatorId;
    private String initiatorName;
    private Long deptId;
    private Map<String, Object> formData;
}
