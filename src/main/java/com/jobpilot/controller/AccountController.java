package com.jobpilot.controller;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ApiResponse;
import com.jobpilot.common.ErrorCode;
import com.jobpilot.common.UnauthorizedException;
import com.jobpilot.security.AuthInterceptor;
import com.jobpilot.security.TokenBlacklistService;
import com.jobpilot.security.UserContext;
import com.jobpilot.service.AccountDeletionService;
import com.jobpilot.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * 账号注销（不可逆）：删除当前租户的全部个人数据与账号本体。
 * <p>
 * 两道确认都做在服务端，前端弹窗只是提示：
 * <ol>
 *   <li>{@code confirm} 必须逐字等于 {@value #CONFIRM_PHRASE}（防误点）；</li>
 *   <li>{@code password} 用当前密码复核身份（防令牌被他人短暂拿到后一键清号）。</li>
 * </ol>
 * 注销成功后把当前令牌的 {@code jti} 拉黑（与登出同一条路，{@link TokenBlacklistService}），
 * 原凭证立刻失效。
 */
@RestController
@RequestMapping("/api/v1/account")
@Validated
public class AccountController {

    static final String CONFIRM_PHRASE = "注销账号";

    private final AccountService accountService;
    private final AccountDeletionService deletionService;
    private final TokenBlacklistService tokenBlacklist;

    public AccountController(AccountService accountService,
                             AccountDeletionService deletionService,
                             TokenBlacklistService tokenBlacklist) {
        this.accountService = accountService;
        this.deletionService = deletionService;
        this.tokenBlacklist = tokenBlacklist;
    }

    public record DeleteAccountRequest(@NotBlank String confirm, @NotBlank String password) {
    }

    /** 注销当前账号：要求输入确认语 + 当前密码；成功返回各表删除行数 */
    @PostMapping("/delete")
    public ApiResponse<AccountDeletionService.DeletionResult> delete(
            @RequestBody @Validated DeleteAccountRequest request, HttpServletRequest httpRequest) {
        if (!CONFIRM_PHRASE.equals(request.confirm().strip())) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "确认文字不匹配：请输入「" + CONFIRM_PHRASE + "」");
        }
        String userId = UserContext.require();
        if (!accountService.verifyPassword(userId, request.password())) {
            throw new ApiException(ErrorCode.BAD_CREDENTIALS, "密码不正确");
        }
        AccountDeletionService.DeletionResult result = deletionService.deleteAccount(userId);

        // 当前令牌作废（jti 进黑名单）；属性缺失按 401 暴露，与 AuthController.logout 同一约定
        String jti = (String) httpRequest.getAttribute(AuthInterceptor.ATTR_JTI);
        Instant expiresAt = (Instant) httpRequest.getAttribute(AuthInterceptor.ATTR_EXPIRES_AT);
        if (jti == null || expiresAt == null) {
            throw new UnauthorizedException("缺少可注销的会话");
        }
        tokenBlacklist.revoke(jti, expiresAt);
        return ApiResponse.ok(result);
    }
}
