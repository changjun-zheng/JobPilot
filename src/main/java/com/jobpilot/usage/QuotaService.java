package com.jobpilot.usage;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

/**
 * 每日 token 配额核算：读取当日 {@code usage_record} 中 LLM_TOKEN 维度的输入+输出 token。
 * <p>只做聚合读取，不新增表；限额来自 {@link QuotaProperties}。</p>
 */
@Service
public class QuotaService {

    private final UsageSummaryService usageSummaryService;
    private final QuotaProperties properties;

    public QuotaService(UsageSummaryService usageSummaryService, QuotaProperties properties) {
        this.usageSummaryService = usageSummaryService;
        this.properties = properties;
    }

    public record QuotaStatus(long dailyLimit, long usedTokens, long remainingTokens,
                              LocalDate date, boolean exceeded) {
    }

    public QuotaStatus status() {
        LocalDate today = LocalDate.now();
        UsageSummaryService.UsageSummary summary = usageSummaryService.summary(today, today);
        long used = summary.dimensions().stream()
                .filter(d -> UsageDimension.LLM_TOKEN.name().equals(d.dimension()))
                .mapToLong(d -> d.promptTokens() + d.completionTokens())
                .sum();
        long limit = properties.getDailyTokenLimit();
        if (limit <= 0) {
            return new QuotaStatus(0, used, -1, today, false);
        }
        long remaining = Math.max(0, limit - used);
        return new QuotaStatus(limit, used, remaining, today, used >= limit);
    }

    /** 超出每日配额时抛 429（复用 RATE_LIMITED；不修改错误码枚举） */
    public void assertWithinQuota() {
        QuotaStatus status = status();
        if (status.exceeded()) {
            throw new ApiException(ErrorCode.RATE_LIMITED,
                    "今日 token 配额已用尽（已用 " + status.usedTokens() + " / 上限 " + status.dailyLimit()
                            + "），请明天再试或调整配额配置");
        }
    }
}
