package com.jobpilot.controller;

import com.jobpilot.common.ApiResponse;
import com.jobpilot.security.UserContext;
import com.jobpilot.usage.QuotaService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 当前用户当日 token 配额查询（I-5）；租户身份由 JWT 决定。 */
@RestController
@RequestMapping("/api/v1/quota")
public class QuotaController {

    private final QuotaService quotaService;

    public QuotaController(QuotaService quotaService) {
        this.quotaService = quotaService;
    }

    @GetMapping
    public ApiResponse<QuotaService.QuotaStatus> status() {
        UserContext.require();
        return ApiResponse.ok(quotaService.status());
    }
}
