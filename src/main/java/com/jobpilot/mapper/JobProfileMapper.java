package com.jobpilot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jobpilot.domain.JobProfileEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface JobProfileMapper extends BaseMapper<JobProfileEntity> {
}
