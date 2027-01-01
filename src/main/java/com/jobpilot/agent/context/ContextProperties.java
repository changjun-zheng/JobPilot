package com.jobpilot.agent.context;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Context Engineering 配置（{@code jobpilot.agent.context.*}，P0-b）。
 * <p>默认值落在 application.yml；record 只保留规范构造器以保证 Spring Boot 绑定。</p>
 */
@ConfigurationProperties(prefix = "jobpilot.agent.context")
public record ContextProperties(
        int maxInputTokens,
        int maxRecentMessages,
        boolean summarizeEnabled,
        int summarizeTriggerMessages,
        int summarizeKeepRecent,
        int maxRelatedMemories,
        int maxProfileMemories
) {
}
