package com.jobpilot.agent.definition;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 首轮确定性意图路由配置（{@code jobpilot.agent.intent-routing.*}）。
 * <p>缺省开启：最高分至少 {@code min-score}，且相对次高分领先至少 {@code min-margin}；
 * 非法非正值回落默认值。关闭后首轮未显式指定 Agent 时始终回落 {@code job_copilot}。</p>
 */
@ConfigurationProperties(prefix = "jobpilot.agent.intent-routing")
public class IntentRoutingProperties {

    public static final int DEFAULT_MIN_SCORE = 2;
    public static final int DEFAULT_MIN_MARGIN = 1;

    private boolean enabled = true;
    private int minScore = DEFAULT_MIN_SCORE;
    private int minMargin = DEFAULT_MIN_MARGIN;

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
}
