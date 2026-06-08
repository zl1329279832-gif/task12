package com.example.workflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.workflow.domain.entity.WfTemplate;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface WfTemplateMapper extends BaseMapper<WfTemplate> {
}
