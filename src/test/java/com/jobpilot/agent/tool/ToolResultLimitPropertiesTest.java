package com.jobpilot.agent.tool;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolResultLimitPropertiesTest {

    @Test
    void defaultsToFourThousandChars() {
        ToolResultLimitProperties props = new ToolResultLimitProperties();

        assertThat(props.getMaxModelChars()).isEqualTo(4000);
        assertThat(props.getMaxModelChars()).isEqualTo(ToolResultLimitProperties.DEFAULT_MAX_MODEL_CHARS);
    }

    @Test
    void nonPositiveFallsBackToDefault() {
        ToolResultLimitProperties props = new ToolResultLimitProperties();

        props.setMaxModelChars(0);
        assertThat(props.getMaxModelChars()).isEqualTo(ToolResultLimitProperties.DEFAULT_MAX_MODEL_CHARS);

        props.setMaxModelChars(-10);
        assertThat(props.getMaxModelChars()).isEqualTo(ToolResultLimitProperties.DEFAULT_MAX_MODEL_CHARS);

        props.setMaxModelChars(123);
        assertThat(props.getMaxModelChars()).isEqualTo(123);
    }
}
