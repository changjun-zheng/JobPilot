package com.jobpilot.agent.guard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UntrustedContentTest {

    @Test
    void wrapsWithFixedTagAndToolAttribute() {
        assertThat(UntrustedContent.wrap("knowledge_search", "证据原文"))
                .isEqualTo("<untrusted_content tool=\"knowledge_search\">证据原文</untrusted_content>");
    }

    @Test
    void sanitizesIllegalSourceCharactersToPreventAttributeInjection() {
        String wrapped = UntrustedContent.wrap("x\" onload=\"alert(1)", "body");

        assertThat(wrapped).startsWith("<untrusted_content tool=\"")
                .endsWith("\">body</untrusted_content>");
        assertThat(wrapped).doesNotContain("onload=\"");
        assertThat(wrapped).contains("tool=\"x__onload__alert_1_\"");
    }

    @Test
    void nullOrBlankSourceBecomesUnknownAndNullTextBecomesEmpty() {
        assertThat(UntrustedContent.wrap(null, null))
                .isEqualTo("<untrusted_content tool=\"unknown\"></untrusted_content>");
        assertThat(UntrustedContent.wrap("///", "x"))
                .isEqualTo("<untrusted_content tool=\"___\">x</untrusted_content>");
    }
}
