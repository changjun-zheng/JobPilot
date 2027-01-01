package com.jobpilot.ai.adapter;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 两档模型路由与上游熔断配置（{@code jobpilot.agent.routing.*}，P1 11.3）。
 *
 * <p>模型名默认全空：不配置分档/备用模型时行为与旧版单模型完全一致；
 * 非正阈值与非法冷却时间回落默认值。</p>
 */
@ConfigurationProperties(prefix = "jobpilot.agent.routing")
public class ModelRoutingProperties {

    public static final int DEFAULT_STRONG_THRESHOLD_CHARS = 600;
    public static final int DEFAULT_FAILURE_THRESHOLD = 3;
    public static final Duration DEFAULT_COOLDOWN = Duration.ofSeconds(30);

    private boolean enabled = true;
    private String fastModel = "";
    private String strongModel = "";
    private int strongThresholdChars = DEFAULT_STRONG_THRESHOLD_CHARS;
    private String fallbackModel = "";
    private int failureThreshold = DEFAULT_FAILURE_THRESHOLD;
    private Duration cooldown = DEFAULT_COOLDOWN;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getFastModel() {
        return fastModel;
    }

    public void setFastModel(String fastModel) {
        this.fastModel = normalizeModel(fastModel);
    }

    public String getStrongModel() {
        return strongModel;
    }

    public void setStrongModel(String strongModel) {
        this.strongModel = normalizeModel(strongModel);
    }

    public int getStrongThresholdChars() {
        return strongThresholdChars;
    }

    public void setStrongThresholdChars(int strongThresholdChars) {
        this.strongThresholdChars = strongThresholdChars <= 0
                ? DEFAULT_STRONG_THRESHOLD_CHARS : strongThresholdChars;
    }

    public String getFallbackModel() {
        return fallbackModel;
    }

    public void setFallbackModel(String fallbackModel) {
        this.fallbackModel = normalizeModel(fallbackModel);
    }

    public int getFailureThreshold() {
        return failureThreshold;
    }

    public void setFailureThreshold(int failureThreshold) {
        this.failureThreshold = failureThreshold <= 0
                ? DEFAULT_FAILURE_THRESHOLD : failureThreshold;
    }

    public Duration getCooldown() {
        return cooldown;
    }

    public void setCooldown(Duration cooldown) {
        this.cooldown = cooldown == null || cooldown.isZero() || cooldown.isNegative()
                ? DEFAULT_COOLDOWN : cooldown;
    }

    /** 是否配置了 fast/strong 任一档位模型 */
    public boolean hasTierModels() {
        return !fastModel.isBlank() || !strongModel.isBlank();
    }

    /** 是否至少配置了一个路由/备用模型（未配置时熔断旁路） */
    public boolean hasAnyModel() {
        return hasTierModels() || !fallbackModel.isBlank();
    }

    private static String normalizeModel(String model) {
        return model == null ? "" : model.trim();
    }
}
