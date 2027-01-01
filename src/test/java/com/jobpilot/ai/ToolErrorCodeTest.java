package com.jobpilot.ai;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolErrorCodeTest {

    @Test
    void transientFailuresAreRetryable() {
        assertThat(ToolErrorCode.isRetryable(ToolErrorCode.TIMEOUT)).isTrue();
        assertThat(ToolErrorCode.isRetryable(ToolErrorCode.UPSTREAM_UNAVAILABLE)).isTrue();
        assertThat(ToolErrorCode.isRetryable(ToolErrorCode.TOOL_FAILED)).isTrue();
    }

    @Test
    void deterministicFailuresAreNotRetryable() {
        assertThat(ToolErrorCode.isRetryable(ToolErrorCode.INVALID_ARGUMENTS)).isFalse();
        assertThat(ToolErrorCode.isRetryable(ToolErrorCode.UNKNOWN_TOOL)).isFalse();
        assertThat(ToolErrorCode.isRetryable(ToolErrorCode.NOT_FOUND)).isFalse();
    }

    @Test
    void nullAndUnknownCodesAreNotRetryable() {
        assertThat(ToolErrorCode.isRetryable(null)).isFalse();
        assertThat(ToolErrorCode.isRetryable("SOMETHING_NEW")).isFalse();
    }

    @Test
    void onlyFailedResultsCanBeRetryable() {
        ToolExecutionResult failed = ToolExecutionResult.failed("c1", "t", "失败", ToolErrorCode.TIMEOUT);
        assertThat(failed.retryable()).isTrue();

        ToolExecutionResult failedDeterministic = ToolExecutionResult.failed(
                "c2", "t", "参数非法", ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(failedDeterministic.retryable()).isFalse();

        ToolExecutionResult success = ToolExecutionResult.success("c3", "t", "ok", null);
        assertThat(success.retryable()).isFalse();

        ToolExecutionResult pending = ToolExecutionResult.pendingApproval("c4", "t", "待审批", null);
        assertThat(pending.retryable()).isFalse();
    }
}
