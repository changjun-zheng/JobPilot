package com.jobpilot.agent.definition;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 首轮意图路由配置（{@code jobpilot.agent.intent-routing.*}）。
 * <p>缺省开启确定性规则路由：最高分至少 {@code min-score}，且相对次高分领先至少 {@code min-margin}；
 * 非法非正值回落默认值。关闭后首轮未显式指定 Agent 时始终回落 {@code job_copilot}。
 * {@code llm-fallback} 是规则未命中时的可选模型兜底（默认关闭，避免普通首轮请求额外调用模型）。</p>
 */
@ConfigurationProperties(prefix = "jobpilot.agent.intent-routing")
public class IntentRoutingProperties {

    public static final int DEFAULT_MIN_SCORE = 2;
    public static final int DEFAULT_MIN_MARGIN = 1;

    private boolean enabled = true;
    private int minScore = DEFAULT_MIN_SCORE;
    private int minMargin = DEFAULT_MIN_MARGIN;
    private LlmFallback llmFallback = new LlmFallback();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMinScore() {
        return minScore;
    }

    public void setMinScore(int minScore) {
        this.minScore = minScore < 1 ? DEFAULT_MIN_SCORE : minScore;
    }

    public int getMinMargin() {
        return minMargin;
    }

    public void setMinMargin(int minMargin) {
        this.minMargin = minMargin < 0 ? DEFAULT_MIN_MARGIN : minMargin;
    }

    public LlmFallback getLlmFallback() {
        return llmFallback;
    }

    public void setLlmFallback(LlmFallback llmFallback) {
        this.llmFallback = llmFallback == null ? new LlmFallback() : llmFallback;
    }

    /** 首轮 LLM 意图兜底配置（{@code jobpilot.agent.intent-routing.llm-fallback.*}） */
    public static class LlmFallback {

        public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);
        public static final int DEFAULT_MAX_MESSAGE_CHARS = 1500;

        private boolean enabled = false;
        private Duration timeout = DEFAULT_TIMEOUT;
        private int maxMessageChars = DEFAULT_MAX_MESSAGE_CHARS;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public Duration getTimeout() {
            return timeout == null || timeout.isZero() || timeout.isNegative()
                    ? DEFAULT_TIMEOUT : timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout == null || timeout.isZero() || timeout.isNegative()
                    ? DEFAULT_TIMEOUT : timeout;
        }

        public int getMaxMessageChars() {
            return maxMessageChars <= 0 ? DEFAULT_MAX_MESSAGE_CHARS : maxMessageChars;
        }

        public void setMaxMessageChars(int maxMessageChars) {
            this.maxMessageChars = maxMessageChars <= 0 ? DEFAULT_MAX_MESSAGE_CHARS : maxMessageChars;
        }
    }
}
