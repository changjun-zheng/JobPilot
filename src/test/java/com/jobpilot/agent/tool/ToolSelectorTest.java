package com.jobpilot.agent.tool;

import com.jobpilot.agent.AgentTool;
import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolDefinition;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ToolSelectorTest {

    @Test
    void disabledReturnsAllCandidatesUnchanged() {
        List<ToolDefinition> candidates = defs("a_tool", "b_tool", "c_tool", "d_tool");
        ToolSelector selector = selector(props(false, 2), tools("a_tool", "b_tool", "c_tool", "d_tool"));

        List<ToolDefinition> result = selector.select(candidates, "随便问点什么");

        assertThat(result).containsExactlyElementsOf(candidates);
    }

    @Test
    void candidatesWithinLimitReturnedUnchanged() {
        List<ToolDefinition> candidates = defs("a_tool", "b_tool", "c_tool");
        ToolSelector selector = selector(props(true, 6), tools("a_tool", "b_tool", "c_tool"));

        List<ToolDefinition> result = selector.select(candidates, "随便问点什么");

        assertThat(result).containsExactlyElementsOf(candidates);
    }

    @Test
    void selectsKeywordMatchedToolAndRestoresOriginalOrder() {
        List<ToolDefinition> candidates = defs("application_create", "application_query",
                "application_stats", "memory_note", "other_tool");
        List<FakeTool> fakes = List.of(
                new FakeTool("application_create", "创建一条投递记录", List.of("记一下"), false),
                new FakeTool("application_query", "查询投递记录", List.of("投递记录"), false),
                new FakeTool("application_stats", "按状态统计数量", List.of("多少家", "一共"), false),
                new FakeTool("memory_note", "记录长期偏好", List.of("偏好"), false),
                new FakeTool("other_tool", "其他工具", List.of(), false)
        );
        ToolSelector selector = selector(props(true, 2), fakes);

        List<ToolDefinition> result = selector.select(candidates, "我一共投了多少家公司");

        assertThat(result).extracting(ToolDefinition::name)
                .containsExactly("application_create", "application_stats");
    }

    @Test
    void pinnedToolAlwaysKeptEvenWithZeroScoreAndTakesOneSlot() {
        List<ToolDefinition> candidates = defs("a_other", "b_stats", "knowledge_search");
        List<FakeTool> fakes = List.of(
                new FakeTool("a_other", "其他工具", List.of(), false),
                new FakeTool("b_stats", "按状态统计数量", List.of("多少家"), false),
                new FakeTool("knowledge_search", "检索求职知识库", List.of(), true)
        );
        ToolSelector selector = selector(props(true, 2), fakes);

        List<ToolDefinition> result = selector.select(candidates, "我一共投了多少家公司");

        assertThat(result).extracting(ToolDefinition::name)
                .containsExactly("b_stats", "knowledge_search");
    }

    @Test
    void pinnedToolsCanExceedLimitAndAreAllPreserved() {
        List<ToolDefinition> candidates = defs("a_pin", "b_pin", "c_other");
        List<FakeTool> fakes = List.of(
                new FakeTool("a_pin", "常驻 A", List.of(), true),
                new FakeTool("b_pin", "常驻 B", List.of(), true),
                new FakeTool("c_other", "普通 C", List.of("普通"), false)
        );
        ToolSelector selector = selector(props(true, 1), fakes);

        List<ToolDefinition> result = selector.select(candidates, "普通问题");

        assertThat(result).extracting(ToolDefinition::name).containsExactly("a_pin", "b_pin");
    }

    @Test
    void blankQueryFallsBackToAlphabeticalWithoutThrowing() {
        List<ToolDefinition> candidates = defs("b_tool", "a_tool", "c_tool");
        ToolSelector selector = selector(props(true, 2), tools("a_tool", "b_tool", "c_tool"));

        List<ToolDefinition> result = selector.select(candidates, "   ");

        assertThat(result).extracting(ToolDefinition::name).containsExactly("b_tool", "a_tool");
    }

    @Test
    void sameInputProducesIdenticalResultTwice() {
        List<ToolDefinition> candidates = defs("application_stats", "knowledge_search",
                "application_query", "application_create", "memory_note", "jd_analyze",
                "save_jd", "other");
        List<FakeTool> fakes = new ArrayList<>(List.of(
                new FakeTool("application_stats", "按状态统计数量", List.of("多少家", "一共"), false),
                new FakeTool("application_query", "查询投递记录", List.of("投递记录"), false),
                new FakeTool("application_create", "创建一条投递记录", List.of("记一下"), false),
                new FakeTool("memory_note", "记录长期偏好", List.of("偏好"), false),
                new FakeTool("jd_analyze", "分析岗位 JD", List.of("jd"), false),
                new FakeTool("save_jd", "保存分析到知识库", List.of("保存到知识库"), false),
                new FakeTool("other", "其他工具", List.of(), false),
                new FakeTool("knowledge_search", "检索求职知识库", List.of(), true)
        ));
        ToolSelector selector = selector(props(true, 6), fakes);

        List<ToolDefinition> first = selector.select(candidates, "我一共投了多少家公司");
        List<ToolDefinition> second = selector.select(candidates, "我一共投了多少家公司");

        assertThat(first).extracting(ToolDefinition::name).containsExactlyElementsOf(
                second.stream().map(ToolDefinition::name).toList());
        assertThat(first).extracting(ToolDefinition::name).contains("knowledge_search", "application_stats");
        assertThat(first).hasSize(6);
    }

    @Test
    void scoreCombinesNameKeywordAndDescriptionHits() {
        ToolSelector selector = selector(props(true, 2), tools("foo_bar", "other"));
        ToolDefinition definition = new ToolDefinition("foo_bar", "alpha beta", "{}");

        // 全名 foo_bar +5；工具名 token foo/bar 各 +3；关键词 kw +4；描述 token alpha +1
        int score = selector.score(definition, List.of("kw"), "foo_bar kw alpha");

        assertThat(score).isEqualTo(5 + 3 + 3 + 4 + 1);
    }

    @Test
    void queryTokensUseCjkBigramsAndLatinWords() {
        assertThat(ToolSelector.queryTokens("分析 JD 要求"))
                .containsExactlyInAnyOrder("jd", "分析", "要求");
    }

    private ToolSelectionProperties props(boolean enabled, int maxTools) {
        ToolSelectionProperties props = new ToolSelectionProperties();
        props.setEnabled(enabled);
        props.setMaxTools(maxTools);
        return props;
    }

    private ToolSelector selector(ToolSelectionProperties props, List<? extends AgentTool> tools) {
        return new ToolSelector(new AgentToolRegistry(new ArrayList<>(tools)), props);
    }

    private List<ToolDefinition> defs(String... names) {
        List<ToolDefinition> result = new ArrayList<>();
        for (String name : names) {
            result.add(new ToolDefinition(name, "desc of " + name, "{}"));
        }
        return result;
    }

    private List<FakeTool> tools(String... names) {
        List<FakeTool> result = new ArrayList<>();
        for (String name : names) {
            result.add(new FakeTool(name, "desc of " + name, List.of(), false));
        }
        return result;
    }

    private record FakeTool(String name, String description, List<String> keywords, boolean alwaysInclude)
            implements AgentTool {

        @Override
        public String inputSchema() {
            return "{}";
        }

        @Override
        public ApprovalMode approvalMode() {
            return ApprovalMode.AUTO;
        }

        @Override
        public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
            return null;
        }
    }
}
