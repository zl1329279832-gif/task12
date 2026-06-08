package com.example.workflow.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workflow.domain.entity.WfTemplate;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.SaveTemplateRequest;
import com.example.workflow.enums.TemplateStatus;
import com.example.workflow.exception.BusinessException;
import com.example.workflow.mapper.WfTemplateMapper;
import com.example.workflow.mapper.WfTemplateVersionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 模板管理服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TemplateServiceImpl {

    private final WfTemplateMapper templateMapper;
    private final WfTemplateVersionMapper versionMapper;

    /**
     * 保存模板（草稿）
     */
    @Transactional(rollbackFor = Exception.class)
    public Long saveTemplate(SaveTemplateRequest request) {
        log.info("保存模板: code={}, name={}", request.getTemplateCode(), request.getTemplateName());

        WfTemplate template;
        if (request.getTemplateId() != null) {
            // 更新
            template = templateMapper.selectById(request.getTemplateId());
            if (template == null) {
                throw new BusinessException("模板不存在");
            }
            template.setTemplateName(request.getTemplateName());
            template.setDescription(request.getDescription());
            template.setCategoryCode(request.getCategoryCode());
            template.setFormConfig(request.getFormConfig());
            templateMapper.updateById(template);
        } else {
            // 新建
            template = new WfTemplate();
            template.setTemplateCode(request.getTemplateCode());
            template.setTemplateName(request.getTemplateName());
            template.setDescription(request.getDescription());
            template.setCategoryCode(request.getCategoryCode());
            template.setFormConfig(request.getFormConfig());
            template.setStatus(TemplateStatus.DRAFT.getCode());
            template.setCurrentVersion(0);
            templateMapper.insert(template);
        }

        // 保存版本草稿
        WfTemplateVersion version = new WfTemplateVersion();
        version.setTemplateId(template.getId());
        version.setVersion(template.getCurrentVersion() + 1);
        version.setProcessDefinition(request.getProcessDefinition());
        version.setFormConfig(request.getFormConfig());
        version.setChangeLog(request.getChangeLog());
        version.setStatus("DRAFT");
        versionMapper.insert(version);

        return template.getId();
    }

    /**
     * 发布模板
     */
    @Transactional(rollbackFor = Exception.class)
    public void publishTemplate(Long templateId) {
        log.info("发布模板: templateId={}", templateId);

        WfTemplate template = templateMapper.selectById(templateId);
        if (template == null) {
            throw new BusinessException("模板不存在");
        }

        // 获取最新草稿版本
        WfTemplateVersion draftVersion = versionMapper.selectOne(
                new LambdaQueryWrapper<WfTemplateVersion>()
                        .eq(WfTemplateVersion::getTemplateId, templateId)
                        .eq(WfTemplateVersion::getStatus, "DRAFT")
                        .orderByDesc(WfTemplateVersion::getVersion)
                        .last("LIMIT 1")
        );

        if (draftVersion == null) {
            throw new BusinessException("没有可发布的草稿版本");
        }

        // 发布版本
        draftVersion.setStatus("PUBLISHED");
        versionMapper.updateById(draftVersion);

        // 更新模板状态和版本号
        template.setStatus(TemplateStatus.PUBLISHED.getCode());
        template.setCurrentVersion(draftVersion.getVersion());
        templateMapper.updateById(template);

        log.info("模板发布成功: templateId={}, version={}", templateId, draftVersion.getVersion());
    }

    /**
     * 停用模板
     */
    public void disableTemplate(Long templateId) {
        WfTemplate template = templateMapper.selectById(templateId);
        if (template == null) {
            throw new BusinessException("模板不存在");
        }
        template.setStatus(TemplateStatus.DISABLED.getCode());
        templateMapper.updateById(template);
    }

    /**
     * 查询模板列表
     */
    public Page<WfTemplate> listTemplates(int pageNum, int pageSize, String keyword) {
        Page<WfTemplate> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<WfTemplate> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isEmpty()) {
            wrapper.like(WfTemplate::getTemplateName, keyword)
                    .or()
                    .like(WfTemplate::getTemplateCode, keyword);
        }
        wrapper.orderByDesc(WfTemplate::getCreateTime);
        return templateMapper.selectPage(page, wrapper);
    }

    /**
     * 查询模板详情
     */
    public WfTemplate getTemplate(Long templateId) {
        WfTemplate template = templateMapper.selectById(templateId);
        if (template == null) {
            throw new BusinessException("模板不存在");
        }
        return template;
    }

    /**
     * 查询模板版本列表
     */
    public List<WfTemplateVersion> listVersions(Long templateId) {
        return versionMapper.selectList(
                new LambdaQueryWrapper<WfTemplateVersion>()
                        .eq(WfTemplateVersion::getTemplateId, templateId)
                        .orderByDesc(WfTemplateVersion::getVersion)
        );
    }

    /**
     * 查询模板版本详情
     */
    public WfTemplateVersion getVersion(Long versionId) {
        return versionMapper.selectById(versionId);
    }
}
