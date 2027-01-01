package com.jobpilot.usage;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuotaServiceTest {

    private final UsageSummaryService summaryService = mock(UsageSummaryService.class);

    private UsageSummaryService.UsageSummary summaryWith(long prompt, long completion) {
        return new UsageSummaryService.UsageSummary(List.of(
                new UsageSummaryService.DimensionUsage(UsageDimension.LLM_TOKEN.name(),
                        2, 0, prompt, completion, 0, 0, 0, List.of())),
                new UsageSummaryService.StorageUsage(0, 0));
    }

    @Test
    void statusComputesRemainingFromLlmTokenDimensionOnly() {
        when(summaryService.summary(any(), any())).thenReturn(summaryWith(1200, 300));
        QuotaProperties properties = new QuotaProperties();
        properties.setDailyTokenLimit(5000);
        QuotaService service = new QuotaService(summaryService, properties);

        QuotaService.QuotaStatus status = service.status();

        assertThat(status.usedTokens()).isEqualTo(1500);
        assertThat(status.remainingTokens()).isEqualTo(3500);
        assertThat(status.exceeded()).isFalse();
    }

    @Test
    void exceededQuotaThrowsRateLimited() {
        when(summaryService.summary(any(), any())).thenReturn(summaryWith(4000, 1000));
        QuotaProperties properties = new QuotaProperties();
        properties.setDailyTokenLimit(5000);
        QuotaService service = new QuotaService(summaryService, properties);

        assertThat(service.status().exceeded()).isTrue();
        assertThatThrownBy(service::assertWithinQuota)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.RATE_LIMITED));
    }

    @Test
    void nonPositiveLimitDisablesQuota() {
        when(summaryService.summary(any(), any())).thenReturn(summaryWith(999999, 0));
        QuotaProperties properties = new QuotaProperties();
        properties.setDailyTokenLimit(0);
        QuotaService service = new QuotaService(summaryService, properties);

        assertThat(service.status().exceeded()).isFalse();
        assertThat(service.status().remainingTokens()).isEqualTo(-1);
        service.assertWithinQuota();
    }
}
