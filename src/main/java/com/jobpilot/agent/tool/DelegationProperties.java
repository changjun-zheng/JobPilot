package com.jobpilot.agent.tool;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 子 Agent 委托配置（{@code jobpilot.agent.delegation.*}）。
 * <p>缺省开启；{@code max-task-chars} 按 Unicode 码点限制任务说明长度，
 * 非法非正值回落 4000。关闭时委托工具仍注册（启动期白名单校验需要），调用返回失败。</p>
 */
@ConfigurationProperties(prefix = "jobpilot.agent.delegation")
public class DelegationProperties {

    public static final int DEFAULT_MAX_TASK_CHARS = 4000;

    private boolean enabled = true;
    private int maxTaskChars = DEFAULT_MAX_TASK_CHARS;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxTaskChars() {
        return maxTaskChars;
    }

    public void setMaxTaskChars(int maxTaskChars) {
        this.maxTaskChars = maxTaskChars <= 0 ? DEFAULT_MAX_TASK_CHARS : maxTaskChars;
    }
}
