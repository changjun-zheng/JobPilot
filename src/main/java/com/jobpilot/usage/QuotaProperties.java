package com.jobpilot.usage;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 每日 token 配额（I-5）。默认 50,000；{@code <=0} 表示不限（本地/测试可关闭）。
 */
@Component
@ConfigurationProperties(prefix = "jobpilot.quota")
public class QuotaProperties {

    private long dailyTokenLimit = 50_000;

    public long getDailyTokenLimit() {
        return dailyTokenLimit;
    }

    public void setDailyTokenLimit(long dailyTokenLimit) {
        this.dailyTokenLimit = dailyTokenLimit;
    }
}
