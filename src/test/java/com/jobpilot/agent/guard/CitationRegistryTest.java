package com.jobpilot.agent.guard;

import com.jobpilot.ai.Citation;
import com.jobpilot.ai.ToolExecutionResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class CitationRegistryTest {

    @Test
    void firstToolResultKeepsNumbersAndRegistersCitationsInOrder() {
        CitationRegistry registry = new CitationRegistry();
        ToolExecutionResult result = ToolExecutionResult.success("c1", "knowledge_search",
                "[1] 证据A\n[2] 证据B", null, List.of(citation("d1"), citation("d2")));

        String text = registry.attach(result);

        assertThat(text).isEqualTo("[1] 证据A\n[2] 证据B");
        assertThat(registry.size()).isEqualTo(2);
        assertThat(registry.citations()).extracting(Citation::documentId).containsExactly("d1", "d2");
    }

    @Test
    void secondToolResultContinuesGlobalNumberingButLeavesMidTextNumbersAlone() {
        CitationRegistry registry = new CitationRegistry();
        registry.attach(ToolExecutionResult.success("c1", "knowledge_search",
                "[1] A\n[2] B\n[3] C", null, List.of(citation("a"), citation("b"), citation("c"))));

        ToolExecutionResult second = ToolExecutionResult.success("c2", "knowledge_search",
                "[1] D\n[2] E\n正文中的 [9] 不重写", null, List.of(citation("d"), citation("e")));
        String text = registry.attach(second);

        assertThat(text).startsWith("[4] D\n[5] E\n正文中的 [9] 不重写");
        assertThat(registry.size()).isEqualTo(5);
        assertThat(registry.citations()).extracting(Citation::documentId)
                .containsExactly("a", "b", "c", "d", "e");
    }

    @Test
    void toolWithoutCitationsReturnsTextVerbatimAndDoesNotOccupyNumbers() {
        CitationRegistry registry = new CitationRegistry();
        ToolExecutionResult plain = ToolExecutionResult.success("c1", "job_description_analyze",
                "分析结果 [1] 未带引用的文本", null, List.of());

        assertThat(registry.attach(plain)).isEqualTo("分析结果 [1] 未带引用的文本");
        assertThat(registry.size()).isZero();

        ToolExecutionResult withCitations = ToolExecutionResult.success("c2", "knowledge_search",
                "[1] A", null, List.of(citation("x")));
        assertThat(registry.attach(withCitations)).isEqualTo("[1] A");
        assertThat(registry.citations()).extracting(Citation::documentId).containsExactly("x");
    }

    @Test
    void outOfRangeLeadingNumberIsNotRewritten() {
        CitationRegistry registry = new CitationRegistry();
        ToolExecutionResult result = ToolExecutionResult.success("c1", "knowledge_search",
                "[1] A\n[9] 越界行", null, List.of(citation("a")));

        String text = registry.attach(result);

        assertThat(text).isEqualTo("[1] A\n[9] 越界行");
    }

    private static Citation citation(String documentId) {
        return new Citation(documentId, "doc-" + documentId, "章节", "chunk-" + documentId, 0, 1);
    }
}
