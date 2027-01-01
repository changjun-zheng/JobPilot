package com.jobpilot.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 平台职位（全局，**无租户**）：带 JD 的职位，用户侧「找岗位」按它列出。
 * <p>
 * 表在 {@code TENANT_EXEMPT_TABLES} 里；写入口属管理端（{@code PlatformAdminService}），
 * 用户侧只读（{@code PlatformCatalogService}）。状态只有 ACTIVE / ARCHIVED（下架）。
 */
@TableName("platform_job")
public class PlatformJobEntity {

    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    /** 所属公司（platform_company.id） */
    private String companyId;
    private String title;
    private String location;
    /** JD 原文 */
    private String jobDescription;
    /** ACTIVE / ARCHIVED（下架） */
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getCompanyId() {
        return companyId;
    }

    public void setCompanyId(String companyId) {
        this.companyId = companyId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getJobDescription() {
        return jobDescription;
    }

    public void setJobDescription(String jobDescription) {
        this.jobDescription = jobDescription;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
