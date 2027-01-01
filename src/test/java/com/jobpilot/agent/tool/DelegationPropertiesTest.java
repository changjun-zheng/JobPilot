package com.jobpilot.agent.tool;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DelegationPropertiesTest {

    @Test
    void defaultsEnableDelegationWithFourThousandCharTaskLimit() {
        DelegationProperties props = new DelegationProperties();

        assertThat(props.isEnabled()).isTrue();
        assertThat(props.getMaxTaskChars()).isEqualTo(4000);
    }

    @Test
    void nonPositiveMaxTaskCharsFallsBackToDefault() {
        DelegationProperties props = new DelegationProperties();
        props.setMaxTaskChars(0);
        assertThat(props.getMaxTaskChars()).isEqualTo(4000);

        props.setMaxTaskChars(-20);
        assertThat(props.getMaxTaskChars()).isEqualTo(4000);
    }

    @Test
    void validValuesAndSwitchArePreserved() {
        DelegationProperties props = new DelegationProperties();
        props.setEnabled(false);
        props.setMaxTaskChars(120);

        assertThat(props.isEnabled()).isFalse();
        assertThat(props.getMaxTaskChars()).isEqualTo(120);
    }
}
