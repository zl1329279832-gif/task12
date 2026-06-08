package com.example.workflow.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workflow.domain.entity.WfTemplate;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.SaveTemplateRequest;
import com.example.workflow.dto.response.ApiResult;
import com.example.workflow.service.impl.TemplateServiceImpl;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 模板管理接口
 */
@RestController
@RequestMapping("/api/templates")
@RequiredArgsConstructor
public class TemplateController {

    private final TemplateServiceImpl templateService;

    /**
     * 保存模板（草稿）
     */
    @PostMapping
    public ApiResult<Long> saveTemplate(@Valid @RequestBody SaveTemplateRequest request) {
        Long templateId = templateService.saveTemplate(request);
        return ApiResult.success(templateId);
    }

    /**
     * 发布模板
     */
    @PostMapping("/{templateId}/publish")
    public ApiResult<Void> publishTemplate(@PathVariable Long templateId) {
        templateService.publishTemplate(templateId);
        return ApiResult.success();
    }

    /**
     * 停用模板
     */
    @PostMapping("/{templateId}/disable")
    public ApiResult<Void> disableTemplate(@PathVariable Long templateId) {
        templateService.disableTemplate(templateId);
        return ApiResult.success();
    }

    /**
     * 查询模板列表
     */
    @GetMapping
    public ApiResult<Page<WfTemplate>> listTemplates(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String keyword) {
        return ApiResult.success(templateService.listTemplates(pageNum, pageSize, keyword));
    }

    /**
     * 查询模板详情
     */
    @GetMapping("/{templateId}")
    public ApiResult<WfTemplate> getTemplate(@PathVariable Long templateId) {
        return ApiResult.success(templateService.getTemplate(templateId));
    }

    /**
     * 查询模板版本列表
     */
    @GetMapping("/{templateId}/versions")
    public ApiResult<List<WfTemplateVersion>> listVersions(@PathVariable Long templateId) {
        return ApiResult.success(templateService.listVersions(templateId));
    }

    /**
     * 查询版本详情
     */
    @GetMapping("/versions/{versionId}")
    public ApiResult<WfTemplateVersion> getVersion(@PathVariable Long versionId) {
        return ApiResult.success(templateService.getVersion(versionId));
    }
}
