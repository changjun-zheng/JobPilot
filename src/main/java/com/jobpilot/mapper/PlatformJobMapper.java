package com.jobpilot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jobpilot.domain.PlatformJobEntity;

/**
 * 平台职位（带 JD）。
 * <p>
 * {@code platform_job} 在 {@code TENANT_EXEMPT_TABLES} 里——没有 {@code user_id}，全局数据。
 * 查询条件（是否只看在架、关键词、岗位、公司）都在 Service 层拼，这里不写自定义 SQL。
 */
public interface PlatformJobMapper extends BaseMapper<PlatformJobEntity> {
}
