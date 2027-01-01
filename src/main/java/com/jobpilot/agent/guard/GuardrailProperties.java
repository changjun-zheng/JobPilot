package com.jobpilot.agent.guard;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 输入/输出护栏配置（{@code jobpilot.agent.guard.*}，P0-d）。
 */
@ConfigurationProperties(prefix = "jobpilot.agent.guard")
public record GuardrailProperties(
        int maxMessageChars,
        int rateLimitPerMinute,
        boolean blockInjection,
        boolean verifyCitations,
        boolean redactSecrets
) {
}
