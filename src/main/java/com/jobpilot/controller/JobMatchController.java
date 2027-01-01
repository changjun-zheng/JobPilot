package com.jobpilot.controller;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ApiResponse;
import com.jobpilot.common.ErrorCode;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.jobs.JobMatchService;
import com.jobpilot.jobs.JobMatchService.MatchReport;
import com.jobpilot.profile.JobProfileService;
import com.jobpilot.security.UserContext;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 岗位匹配诊断（「岗位匹配」页面用）：与 Agent 工具 {@code job_match} 共用 {@link JobMatchService}。
 *
 * <p>只读、无副作用、无落库：输入 JD 原文，返回命中 / 缺口技能、年限判断与基础分。
 * 租户只取自 {@link UserContext}，请求体里没有也不接受 userId。</p>
 */
@RestController
@RequestMapping("/api/v1/job-match")
public class JobMatchController {

    /** JD 原文上限：长到这种程度多半是贴错了整份文档，拒绝比静默处理更清楚 */
    static final int MAX_JD_CHARS = 20_000;

    private final JobMatchService matchService;
    private final JobProfileService profileService;

    public JobMatchController(JobMatchService matchService, JobProfileService profileService) {
        this.matchService = matchService;
        this.profileService = profileService;
    }

    public record MatchRequest(String jobTitle, String jobDescription) {
    }

    @PostMapping
    public ApiResponse<MatchReport> match(@RequestBody(required = false) MatchRequest request) {
        String userId = UserContext.require();
        String jd = request == null || request.jobDescription() == null ? "" : request.jobDescription().strip();
        if (jd.isEmpty()) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "请粘贴岗位 JD 再做匹配诊断");
        }
        if (jd.length() > MAX_JD_CHARS) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "JD 超过 " + MAX_JD_CHARS + " 字，请只保留岗位职责与要求部分");
        }
        JobProfileEntity profile = profileService.getOrEmpty(userId);
        if (!matchService.hasUsableProfile(profile)) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "请先填写求职画像（技能、经历），再做匹配诊断");
        }
        return ApiResponse.ok(matchService.match(profile, request.jobTitle(), jd));
    }
}
