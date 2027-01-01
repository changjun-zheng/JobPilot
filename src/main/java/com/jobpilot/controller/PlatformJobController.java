package com.jobpilot.controller;

import com.jobpilot.common.ApiResponse;
import com.jobpilot.platform.PlatformCatalogService;
import com.jobpilot.platform.PlatformCatalogService.JobDetail;
import com.jobpilot.platform.PlatformCatalogService.JobSummary;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 平台职位（**全局数据，所有用户可读**，带 JD）。
 * <p>
 * 用户侧「找岗位」的数据来源：列表只给 JD 预览（{@code excerpt}），详情才带原文——
 * 列表接口不会被大文本撑爆，点「查看 JD」或「匹配诊断」时取详情即可。
 * 只返回在架职位且在架公司的职位；写入入口在管理端 {@code AdminPlatformController}。
 */
@RestController
@RequestMapping("/api/v1/jobs")
public class PlatformJobController {

    private final PlatformCatalogService catalogService;

    public PlatformJobController(PlatformCatalogService catalogService) {
        this.catalogService = catalogService;
    }

    /**
     * 查在架职位。
     *
     * @param q         职位名或公司名关键词
     * @param position  岗位字典名称（职位名包含它即命中）
     * @param companyId 只看某家公司
     * @param limit     默认 50，上限 100
     */
    @GetMapping
    public ApiResponse<List<JobSummary>> jobs(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String position,
            @RequestParam(required = false) String companyId,
            @RequestParam(required = false, defaultValue = "0") int limit) {
        return ApiResponse.ok(catalogService.jobs(q, position, companyId, limit));
    }

    /** 职位详情（带 JD 原文）；已下架或不存在 → 404 */
    @GetMapping("/{id}")
    public ApiResponse<JobDetail> job(@PathVariable String id) {
        return ApiResponse.ok(catalogService.job(id));
    }
}
