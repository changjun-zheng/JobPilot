package com.jobpilot.agent.definition;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class IntentRoutingPropertiesTest {

    @Test
    void defaultsEnableRoutingWithThresholdTwoAndMarginOne() {
        IntentRoutingProperties props = new IntentRoutingProperties();

        assertThat(props.isEnabled()).isTrue();
        assertThat(props.getMinScore()).isEqualTo(2);
        assertThat(props.getMinMargin()).isEqualTo(1);
        assertThat(props.getLlmFallback()).isNotNull();
        assertThat(props.getLlmFallback().isEnabled()).isFalse();
        assertThat(props.getLlmFallback().getTimeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(props.getLlmFallback().getMaxMessageChars()).isEqualTo(1500);
    }

    @Test
    void llmFallbackInvalidValuesFallBackToDefaults() {
        IntentRoutingProperties.LlmFallback fallback = new IntentRoutingProperties.LlmFallback();
        fallback.setTimeout(Duration.ZERO);
        fallback.setMaxMessageChars(0);
        assertThat(fallback.getTimeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(fallback.getMaxMessageChars()).isEqualTo(1500);

        fallback.setTimeout(Duration.ofMillis(-1));
        fallback.setMaxMessageChars(-10);
        assertThat(fallback.getTimeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(fallback.getMaxMessageChars()).isEqualTo(1500);

        fallback.setTimeout(null);
        fallback.setMaxMessageChars(800);
        fallback.setEnabled(true);
        assertThat(fallback.getTimeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(fallback.getMaxMessageChars()).isEqualTo(800);
        assertThat(fallback.isEnabled()).isTrue();

        IntentRoutingProperties props = new IntentRoutingProperties();
        props.setLlmFallback(null);
        assertThat(props.getLlmFallback().isEnabled()).isFalse();
    }

    @Test
    void invalidThresholdAndMarginFallBackToDefaults() {
        IntentRoutingProperties props = new IntentRoutingProperties();
        props.setMinScore(0);
        props.setMinMargin(-1);
        assertThat(props.getMinScore()).isEqualTo(2);
        assertThat(props.getMinMargin()).isEqualTo(1);

        props.setMinScore(-5);
        props.setMinMargin(-10);
        assertThat(props.getMinScore()).isEqualTo(2);
        assertThat(props.getMinMargin()).isEqualTo(1);
    }

    @Test
    void validValuesAndSwitchArePreserved() {
        IntentRoutingProperties props = new IntentRoutingProperties();
        props.setEnabled(false);
        props.setMinScore(4);
        props.setMinMargin(0);

        assertThat(props.isEnabled()).isFalse();
        assertThat(props.getMinScore()).isEqualTo(4);
        assertThat(props.getMinMargin()).isZero();
    }
}
