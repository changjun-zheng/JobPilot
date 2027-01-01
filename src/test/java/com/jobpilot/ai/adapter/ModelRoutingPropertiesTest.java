package com.jobpilot.ai.adapter;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class ModelRoutingPropertiesTest {

    @Test
    void defaultsKeepRoutingModelsEmptyAndSafeThresholds() {
        ModelRoutingProperties props = new ModelRoutingProperties();

        assertThat(props.isEnabled()).isTrue();
        assertThat(props.getFastModel()).isEmpty();
        assertThat(props.getStrongModel()).isEmpty();
        assertThat(props.getFallbackModel()).isEmpty();
        assertThat(props.getStrongThresholdChars()).isEqualTo(600);
        assertThat(props.getFailureThreshold()).isEqualTo(3);
        assertThat(props.getCooldown()).isEqualTo(Duration.ofSeconds(30));
        assertThat(props.hasTierModels()).isFalse();
        assertThat(props.hasAnyModel()).isFalse();
    }

    @Test
    void nonPositiveValuesFallBackToDefaults() {
        ModelRoutingProperties props = new ModelRoutingProperties();

        props.setStrongThresholdChars(0);
        props.setFailureThreshold(-1);
        props.setCooldown(Duration.ZERO);
        assertThat(props.getStrongThresholdChars()).isEqualTo(ModelRoutingProperties.DEFAULT_STRONG_THRESHOLD_CHARS);
        assertThat(props.getFailureThreshold()).isEqualTo(ModelRoutingProperties.DEFAULT_FAILURE_THRESHOLD);
        assertThat(props.getCooldown()).isEqualTo(ModelRoutingProperties.DEFAULT_COOLDOWN);

        props.setStrongThresholdChars(10);
        props.setFailureThreshold(2);
        props.setCooldown(Duration.ofMillis(200));
        assertThat(props.getStrongThresholdChars()).isEqualTo(10);
        assertThat(props.getFailureThreshold()).isEqualTo(2);
        assertThat(props.getCooldown()).isEqualTo(Duration.ofMillis(200));
    }

    @Test
    void modelNamesAreTrimmedAndBlankBecomesEmpty() {
        ModelRoutingProperties props = new ModelRoutingProperties();

        props.setFastModel("  fast-m  ");
        props.setStrongModel(null);
        props.setFallbackModel("   ");

        assertThat(props.getFastModel()).isEqualTo("fast-m");
        assertThat(props.getStrongModel()).isEmpty();
        assertThat(props.getFallbackModel()).isEmpty();
        assertThat(props.hasTierModels()).isTrue();
        assertThat(props.hasAnyModel()).isTrue();
    }
}
