package com.jobpilot.agent;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StagnationPropertiesTest {

    @Test
    void defaultsEnabledWithTwoRepeats() {
        StagnationProperties props = new StagnationProperties();

        assertThat(props.isEnabled()).isTrue();
        assertThat(props.getMaxRepeats()).isEqualTo(2);
    }

    @Test
    void nonPositiveMaxRepeatsFallsBackToDefault() {
        StagnationProperties props = new StagnationProperties();

        props.setMaxRepeats(0);
        assertThat(props.getMaxRepeats()).isEqualTo(StagnationProperties.DEFAULT_MAX_REPEATS);

        props.setMaxRepeats(-1);
        assertThat(props.getMaxRepeats()).isEqualTo(StagnationProperties.DEFAULT_MAX_REPEATS);

        props.setMaxRepeats(3);
        assertThat(props.getMaxRepeats()).isEqualTo(3);
    }

    @Test
    void enabledCanBeToggledOff() {
        StagnationProperties props = new StagnationProperties();
        props.setEnabled(false);

        assertThat(props.isEnabled()).isFalse();
    }
}
