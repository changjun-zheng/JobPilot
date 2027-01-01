package com.jobpilot.agent.guard;

import com.jobpilot.ai.Citation;
import com.jobpilot.ai.ToolExecutionResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OutputGuardrailTest {

    private OutputGuardrail guard(boolean verifyCitations, boolean redactSecrets) {
        return new OutputGuardrail(new GuardrailProperties(8000, 20, true, verifyCitations, redactSecrets));
    }

    @Test
    void validCitationsAreKept() {
        CitationRegistry registry = new CitationRegistry();
        registry.attach(ToolExecutionResult.success("c1", "knowledge_search",
                "[1] A\n[2] B", null, List.of(citation("a"), citation("b"))));

        OutputGuardrail.Result result = guard(true, true).sanitize("依据 [1][2] 的结论", registry);

        assertThat(result.text()).isEqualTo("依据 [1][2] 的结论");
        assertThat(result.events()).isEmpty();
    }

    @Test
    void outOfRangeCitationIsReplacedWithQuestionMarkAndLogged() {
        CitationRegistry registry = new CitationRegistry();
        registry.attach(ToolExecutionResult.success("c1", "knowledge_search",
                "[1] A", null, List.of(citation("a"))));

        OutputGuardrail.Result result = guard(true, true).sanitize("说法 [5] 和 [1]", registry);

        assertThat(result.text()).isEqualTo("说法 [?] 和 [1]");
        assertThat(result.events()).singleElement()
                .satisfies(e -> {
                    assertThat(e.rule()).isEqualTo("citation-invalid");
                    assertThat(e.detail()).contains("[5]").contains("1..1");
                });
    }

    @Test
    void citationWithEmptyRegistryIsInvalid() {
        OutputGuardrail.Result result = guard(true, true).sanitize("引用 [1]", new CitationRegistry());

        assertThat(result.text()).isEqualTo("引用 [?]");
        assertThat(result.events()).extracting(GuardrailEvent::rule).containsExactly("citation-invalid");
    }

    @Test
    void secretsAreRedactedAndEventDetailDoesNotLeakThem() {
        String sk = "sk-1234567890abcdefXYZ";
        String bearer = "Bearer abcdefghijklmnop1234";
        String password = "password: supersecret123";

        OutputGuardrail.Result result = guard(true, true)
                .sanitize("key=" + sk + " token=" + bearer + " " + password, new CitationRegistry());

        assertThat(result.text()).doesNotContain(sk, "abcdefghijklmnop1234", "supersecret123");
        assertThat(result.text()).contains("[已脱敏]");
        assertThat(result.events()).isNotEmpty()
                .allSatisfy(e -> {
                    assertThat(e.rule()).isEqualTo("secret-redacted");
                    assertThat(e.detail()).contains("命中规则 #")
                            .doesNotContain(sk, "abcdefghijklmnop1234", "supersecret123");
                });
    }

    @Test
    void disabledSwitchesLeaveTextUntouched() {
        OutputGuardrail.Result result = guard(false, false)
                .sanitize("引用 [9] 且 " + "sk-1234567890abcdefXYZ", new CitationRegistry());

        assertThat(result.text()).isEqualTo("引用 [9] 且 sk-1234567890abcdefXYZ");
        assertThat(result.events()).isEmpty();
    }

    private static Citation citation(String documentId) {
        return new Citation(documentId, "doc-" + documentId, "章节", "chunk-" + documentId, 0, 1);
    }
}
