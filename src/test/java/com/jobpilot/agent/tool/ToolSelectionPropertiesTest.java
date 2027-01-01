package com.jobpilot.agent.tool;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolSelectionPropertiesTest {

    @Test
    void defaultsEnabledWithSixTools() {
        ToolSelectionProperties props = new ToolSelectionProperties();

        assertThat(props.isEnabled()).isTrue();
        assertThat(props.getMaxTools()).isEqualTo(6);
    }

    @Test
    void nonPositiveMaxToolsFallsBackToDefault() {
        ToolSelectionProperties props = new ToolSelectionProperties();

        props.setMaxTools(0);
        assertThat(props.getMaxTools()).isEqualTo(ToolSelectionProperties.DEFAULT_MAX_TOOLS);

        props.setMaxTools(-3);
        assertThat(props.getMaxTools()).isEqualTo(ToolSelectionProperties.DEFAULT_MAX_TOOLS);

        props.setMaxTools(2);
        assertThat(props.getMaxTools()).isEqualTo(2);
    }

    @Test
    void enabledCanBeToggledOff() {
        ToolSelectionProperties props = new ToolSelectionProperties();
        props.setEnabled(false);

        assertThat(props.isEnabled()).isFalse();
    }
}
