package com.jobpilot.agent.definition;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IntentRoutingPropertiesTest {

    @Test
    void defaultsEnableRoutingWithThresholdTwoAndMarginOne() {
        IntentRoutingProperties props = new IntentRoutingProperties();

        assertThat(props.isEnabled()).isTrue();
        assertThat(props.getMinScore()).isEqualTo(2);
        assertThat(props.getMinMargin()).isEqualTo(1);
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
