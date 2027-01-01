package com.jobpilot.agent.tool;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 动态工具裁剪配置（{@code jobpilot.agent.tools.selection.*}）。
 * <p>缺省开启，最多向模型下发 6 个工具；非法非正值回落默认值。</p>
 */
@ConfigurationProperties(prefix = "jobpilot.agent.tools.selection")
public class ToolSelectionProperties {

    public static final int DEFAULT_MAX_TOOLS = 6;

    private boolean enabled = true;
    private int maxTools = DEFAULT_MAX_TOOLS;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxTools() {
        return maxTools;
    }

    public void setMaxTools(int maxTools) {
        this.maxTools = maxTools <= 0 ? DEFAULT_MAX_TOOLS : maxTools;
    }
}
