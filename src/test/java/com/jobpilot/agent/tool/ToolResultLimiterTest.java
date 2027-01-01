package com.jobpilot.agent.tool;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolResultLimiterTest {

    @Test
    void textWithinLimitIsUnchanged() {
        ToolResultLimiter.Limited limited = ToolResultLimiter.limit("hello 世界", 20);

        assertThat(limited.truncated()).isFalse();
        assertThat(limited.text()).isEqualTo("hello 世界");
        assertThat(limited.originalChars()).isEqualTo(8);
        assertThat(limited.keptChars()).isEqualTo(8);
    }

    @Test
    void textAtExactLimitIsUnchanged() {
        ToolResultLimiter.Limited limited = ToolResultLimiter.limit("abcdef", 6);

        assertThat(limited.truncated()).isFalse();
        assertThat(limited.text()).isEqualTo("abcdef");
    }

    @Test
    void overLimitKeepsPrefixAndAppendsMarker() {
        ToolResultLimiter.Limited limited = ToolResultLimiter.limit("x".repeat(25), 10);

        assertThat(limited.truncated()).isTrue();
        assertThat(limited.originalChars()).isEqualTo(25);
        assertThat(limited.keptChars()).isEqualTo(10);
        assertThat(limited.text()).startsWith("xxxxxxxxxx");
        assertThat(limited.text()).doesNotContain("x".repeat(11));
        assertThat(limited.text()).contains("工具结果已截断");
        assertThat(limited.text()).contains("原长 25 字符");
        assertThat(limited.text()).contains("仅保留前 10 字符");
    }

    @Test
    void surrogatePairsAreNotSplit() {
        // 每个 emoji 占 2 个 UTF-16 char，但只算 1 个码点
        String text = "a😀b😀c😀d";
        ToolResultLimiter.Limited limited = ToolResultLimiter.limit(text, 4);

        assertThat(limited.truncated()).isTrue();
        assertThat(limited.originalChars()).isEqualTo(7);
        assertThat(limited.keptChars()).isEqualTo(4);
        assertThat(limited.text()).startsWith("a😀b😀");
        assertThat(limited.text()).doesNotContain("\uD83D\n");
        // 前缀按 4 个码点保留：剩余部分不应以孤立代理项开头
        String markerStart = limited.text().substring(0, limited.text().indexOf('\n'));
        assertThat(markerStart.codePointCount(0, markerStart.length())).isEqualTo(4);
        assertThat(markerStart).isEqualTo("a😀b😀");
    }

    @Test
    void nullAndBlankAreHandledSafely() {
        ToolResultLimiter.Limited nullLimited = ToolResultLimiter.limit(null, 10);
        assertThat(nullLimited.truncated()).isFalse();
        assertThat(nullLimited.text()).isNull();
        assertThat(nullLimited.originalChars()).isZero();

        ToolResultLimiter.Limited blank = ToolResultLimiter.limit("", 10);
        assertThat(blank.truncated()).isFalse();
        assertThat(blank.text()).isEmpty();
        assertThat(blank.originalChars()).isZero();
    }

    @Test
    void nonPositiveLimitMeansUnlimited() {
        String text = "x".repeat(500);
        ToolResultLimiter.Limited limited = ToolResultLimiter.limit(text, 0);

        assertThat(limited.truncated()).isFalse();
        assertThat(limited.text()).isEqualTo(text);
        assertThat(limited.originalChars()).isEqualTo(500);
    }
}
