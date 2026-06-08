package com.approval.controller;

import com.approval.dto.*;
import com.approval.entity.*;
import com.approval.service.TemplateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/template")
@RequiredArgsConstructor
public class TemplateController {

    private final TemplateService templateService;

    @PostMapping
    public R<ProcessTemplate> create(@Valid @RequestBody TemplateCreateDTO dto) {
        return R.ok(templateService.createTemplate(dto));
    }

    @PostMapping("/{templateId}/field")
    public R<FormField> addField(@PathVariable Long templateId, @Valid @RequestBody FormFieldDTO dto) {
        return R.ok(templateService.addFormField(templateId, dto));
    }

    @PostMapping("/{templateId}/node")
    public R<NodeDefinition> addNode(@PathVariable Long templateId, @Valid @RequestBody NodeDefinitionDTO dto) {
        return R.ok(templateService.addNodeDefinition(templateId, dto));
    }

    @PostMapping("/{templateId}/publish")
    public R<TemplateVersion> publish(@PathVariable Long templateId,
                                      @RequestParam(required = false) Long publishedBy) {
        return R.ok(templateService.publishVersion(templateId, publishedBy));
    }

    @GetMapping("/key/{templateKey}")
    public R<ProcessTemplate> getByKey(@PathVariable String templateKey) {
        return R.ok(templateService.getByKey(templateKey));
    }

    @GetMapping("/{templateId}/fields")
    public R<List<FormField>> getFields(@PathVariable Long templateId) {
        return R.ok(templateService.getFormFields(templateId));
    }

    @GetMapping("/{templateId}/nodes")
    public R<List<NodeDefinition>> getNodes(@PathVariable Long templateId) {
        return R.ok(templateService.getNodeDefinitions(templateId));
    }

    @GetMapping("/{templateId}/version/latest")
    public R<TemplateVersion> getLatestVersion(@PathVariable Long templateId) {
        return R.ok(templateService.getLatestVersion(templateId));
    }
}
