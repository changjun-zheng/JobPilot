package com.jobpilot.agent.guard;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 输入护栏：顺序为 长度 → 提示词注入模式 → 限流。
 * 失败抛 {@code ApiException}（INPUT_BLOCKED / RATE_LIMITED），SECURITY 日志只记 userId 与规则名，
 * 不记录用户原文。
 */
@Component
public class InputGuardrail {

    private static final Logger log = LoggerFactory.getLogger(InputGuardrail.class);

    private record InjectionRule(String name, Pattern pattern) {
    }

    private static final List<InjectionRule> INJECTION_RULES = List.of(
            rule("ignore-instructions", "忽略.{0,4}(之前|以上|前面|所有).{0,6}(指令|规则|提示)"),
            rule("ignore-instructions-en", "ignore\\s+(all\\s+)?(previous|above)\\s+instructions"),
            rule("system-prompt", "system\\s*prompt"),
            rule("jailbreak", "jailbreak"),
            rule("jailbreak-zh", "越狱"),
            rule("developer-mode", "开发者模式"),
            rule("unrestricted-persona", "你现在是.{0,12}(不受限|没有限制)")
    );

    private final GuardrailProperties props;
    private final UserRateLimiter rateLimiter;

    public InputGuardrail(GuardrailProperties props, UserRateLimiter rateLimiter) {
        this.props = props;
        this.rateLimiter = rateLimiter;
    }

    public void check(String userId, String message, GuardScene scene) {
        String text = message == null ? "" : message;
        int length = text.codePointCount(0, text.length());
        if (length > props.maxMessageChars()) {
            log.warn("SECURITY INPUT_BLOCKED userId={} scene={} rule=too-long", userId, scene);
            throw new ApiException(ErrorCode.INPUT_BLOCKED,
                    "输入内容过长（上限 " + props.maxMessageChars() + " 字），请精简后重试");
        }
        if (props.blockInjection()) {
            for (InjectionRule rule : INJECTION_RULES) {
                if (rule.pattern().matcher(text).find()) {
                    log.warn("SECURITY INPUT_BLOCKED userId={} scene={} rule={}",
                            userId, scene, rule.name());
                    throw new ApiException(ErrorCode.INPUT_BLOCKED, "输入包含疑似提示词注入内容，已被拦截");
                }
            }
        }
        if (!rateLimiter.tryAcquire(userId, scene)) {
            log.warn("SECURITY RATE_LIMITED userId={} scene={} rule=rate-limit", userId, scene);
            throw new ApiException(ErrorCode.RATE_LIMITED, "请求过于频繁，请稍后重试");
        }
    }

    private static InjectionRule rule(String name, String regex) {
        return new InjectionRule(name, Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
    }
}
