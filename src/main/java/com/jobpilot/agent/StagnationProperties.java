package com.jobpilot.agent;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 重复工具调用停滞检测配置（{@code jobpilot.agent.stagnation.*}）。
 * <p>缺省开启，同一 run 内同一工具签名最多执行 2 次；非法非正值回落默认值。</p>
 */
@ConfigurationProperties(prefix = "jobpilot.agent.stagnation")
public class StagnationProperties {

    public static final int DEFAULT_MAX_REPEATS = 2;

    private boolean enabled = true;
    private int maxRepeats = DEFAULT_MAX_REPEATS;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxRepeats() {
        return maxRepeats;
    }

    public void setMaxRepeats(int maxRepeats) {
        this.maxRepeats = maxRepeats <= 0 ? DEFAULT_MAX_REPEATS : maxRepeats;
    }
}
