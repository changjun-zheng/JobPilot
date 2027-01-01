package com.jobpilot.agent.tool;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 工具结果进入模型历史的长度边界配置（{@code jobpilot.agent.tool-result.*}，P1 11.2b）。
 * <p>单条工具结果最多向模型保留 {@code max-model-chars} 个 Unicode 码点；非法非正值回落默认值。</p>
 */
@ConfigurationProperties(prefix = "jobpilot.agent.tool-result")
public class ToolResultLimitProperties {

    public static final int DEFAULT_MAX_MODEL_CHARS = 4000;

    private int maxModelChars = DEFAULT_MAX_MODEL_CHARS;

    public int getMaxModelChars() {
        return maxModelChars;
    }

    public void setMaxModelChars(int maxModelChars) {
        this.maxModelChars = maxModelChars <= 0 ? DEFAULT_MAX_MODEL_CHARS : maxModelChars;
    }
}
