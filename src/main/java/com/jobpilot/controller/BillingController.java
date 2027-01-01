package com.jobpilot.controller;

import com.jobpilot.billing.BillingService;
import com.jobpilot.common.ApiResponse;
import com.jobpilot.security.UserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 订阅套餐查询与演示兑换码兑换（I-5）；当前不接真实支付渠道。 */
@RestController
@RequestMapping("/api/v1/billing")
public class BillingController {

    private final BillingService billingService;

    public BillingController(BillingService billingService) {
        this.billingService = billingService;
    }

    public record RedeemRequest(String code) {
    }

    @GetMapping("/plan")
    public ApiResponse<BillingService.PlanView> plan() {
        return ApiResponse.ok(billingService.status(UserContext.require()));
    }

    @PostMapping("/redeem")
    public ApiResponse<BillingService.PlanView> redeem(@RequestBody RedeemRequest request) {
        return ApiResponse.ok(billingService.redeem(UserContext.require(),
                request == null ? null : request.code()));
    }
}
