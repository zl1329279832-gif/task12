package com.example.workflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.workflow.domain.entity.WfInstance;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface WfInstanceMapper extends BaseMapper<WfInstance> {
}
