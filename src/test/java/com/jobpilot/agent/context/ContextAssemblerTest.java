package com.jobpilot.agent.context;

import com.jobpilot.agent.definition.AgentDefinition;
import com.jobpilot.ai.AgentMessage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ContextAssemblerTest {

    private final ContextAssembler assembler = new ContextAssembler();
    private final AgentDefinition def = new AgentDefinition(
            "job_copilot", "求职助手", "d", "你是求职助手。", Set.of(), true, null, null);
    private final ContextProperties defaults = new ContextProperties(6000, 24, true, 16, 8, 6, 5);

    @Test
    void layersAppearInL1ToL7Order() {
        ContextInputs inputs = new ContextInputs(
                List.of("<untrusted_content tool=\"x\">证据</untrusted_content>"),
                "旧摘要",
                List.of(new AgentMessage.User("上一轮"), new AgentMessage.Assistant("上一轮回答", List.of())),
                List.of(new MemoryItem("JOB_PREFERENCE", "偏好后端", null)),
                List.of(new MemoryItem("INTERVIEW_WEAKNESS", "并发弱", "多练"))
        );

        AssembledContext ctx = assembler.assemble(def, inputs, "这一轮", defaults);

        assertThat(ctx.messages()).hasSize(8);
        assertThat(ctx.messages().get(0).text()).isEqualTo("你是求职助手。");
        assertThat(ctx.messages().get(1).text()).startsWith(ContextAssembler.MEMORY_PREFIX).contains("偏好后端");
        assertThat(ctx.messages().get(2).text()).contains("旧摘要");
        assertThat(ctx.messages().get(3).text()).startsWith(ContextAssembler.MEMORY_PREFIX).contains("并发弱");
        assertThat(ctx.messages().get(4).text()).contains("untrusted_content");
        assertThat(ctx.messages().get(5).text()).isEqualTo("上一轮");
        assertThat(ctx.messages().get(6).text()).isEqualTo("上一轮回答");
        assertThat(ctx.messages().get(7)).isInstanceOf(AgentMessage.User.class);
        assertThat(ctx.messages().get(7).text()).isEqualTo("这一轮");
        assertThat(ctx.compacted()).isFalse();
        assertThat(ctx.estimatedTokens()).isEqualTo(TokenEstimator.estimateAll(ctx.messages()));
    }

    @Test
    void emptyOptionalLayersAreOmittedCompletely() {
        AssembledContext ctx = assembler.assemble(def, ContextInputs.empty(), "你好", defaults);

        assertThat(ctx.messages()).hasSize(2);
        assertThat(ctx.messages().get(0)).isInstanceOf(AgentMessage.System.class);
        assertThat(ctx.messages().get(1)).isInstanceOf(AgentMessage.User.class);
        assertThat(ctx.estimatedTokens()).isPositive();
    }

    @Test
    void sameInputAlwaysProducesIdenticalMessages() {
        ContextInputs inputs = new ContextInputs(List.of("场景"), "摘要", List.of(new AgentMessage.User("旧")),
                List.of(new MemoryItem("JOB_PREFERENCE", "偏好", null)),
                List.of(new MemoryItem("EXPRESSION_ISSUE", "表达", "备注")));

        AssembledContext first = assembler.assemble(def, inputs, "现在", defaults);
        AssembledContext second = assembler.assemble(def, inputs, "现在", defaults);

        assertThat(first.messages()).extracting(AgentMessage::text)
                .containsExactlyElementsOf(second.messages().stream().map(AgentMessage::text).toList());
        assertThat(first.estimatedTokens()).isEqualTo(second.estimatedTokens());
    }

    @Test
    void overBudgetDropsOldestWindowMessagesFirst() {
        List<AgentMessage> prior = List.of(
                new AgentMessage.User("历史消息0"),
                new AgentMessage.User("历史消息1"),
                new AgentMessage.User("历史消息2"),
                new AgentMessage.User("历史消息3"),
                new AgentMessage.User("历史消息4"));
        ContextInputs inputs = new ContextInputs(List.of(), null, prior, List.of(), List.of());
        // 基础：L1(11) + L7(6) = 17；每条“历史消息N” = 4 汉字+1 数字→5 +4 = 9；5 条共 45 → 62
        // 预算 40：丢最旧 3 条后 35 ≤ 40
        ContextProperties tight = new ContextProperties(40, 24, true, 16, 8, 6, 5);

        AssembledContext ctx = assembler.assemble(def, inputs, "问题", tight);

        assertThat(ctx.droppedPriorMessages()).isEqualTo(3);
        assertThat(ctx.messages()).extracting(AgentMessage::text)
                .containsExactly("你是求职助手。", "历史消息3", "历史消息4", "问题");
        assertThat(ctx.estimatedTokens()).isLessThanOrEqualTo(40);
        assertThat(ctx.droppedMemories()).isFalse();
        assertThat(ctx.truncatedAddenda()).isFalse();
        assertThat(ctx.droppedSummary()).isFalse();
    }

    @Test
    void extremeOverBudgetDropsEachLayerInOrderAndKeepsL1AndL7() {
        ContextInputs inputs = new ContextInputs(
                List.of("附加场景块" + "很长的场景描述".repeat(30)),
                "摘要".repeat(150),
                List.of(new AgentMessage.User("旧消息"), new AgentMessage.User("旧消息2")),
                List.of(new MemoryItem("JOB_PREFERENCE", "偏好后端", null),
                        new MemoryItem("JOB_PREFERENCE", "偏好杭州", null)),
                List.of(new MemoryItem("INTERVIEW_WEAKNESS", "并发弱", null),
                        new MemoryItem("INTERVIEW_WEAKNESS", "算法弱", null))
        );
        ContextProperties tiny = new ContextProperties(40, 24, true, 16, 8, 6, 5);

        AssembledContext ctx = assembler.assemble(def, inputs, "问题", tiny);

        assertThat(ctx.droppedPriorMessages()).isEqualTo(2);
        assertThat(ctx.droppedMemories()).isTrue();
        assertThat(ctx.truncatedAddenda()).isTrue();
        assertThat(ctx.droppedSummary()).isTrue();
        assertThat(ctx.messages().get(0).text()).isEqualTo("你是求职助手。");
        assertThat(ctx.messages().get(ctx.messages().size() - 1)).isInstanceOf(AgentMessage.User.class);
        assertThat(ctx.messages().get(ctx.messages().size() - 1).text()).isEqualTo("问题");
        assertThat(ctx.estimatedTokens()).isLessThanOrEqualTo(40);
    }

    @Test
    void trimForBudgetKeepsAllLeadingSystemAndLastUser() {
        List<AgentMessage> history = List.of(
                new AgentMessage.System("规则"),
                new AgentMessage.System("画像"),
                new AgentMessage.User("第一问"),
                new AgentMessage.Assistant("第一答" + "很长的历史回答".repeat(30), List.of()),
                new AgentMessage.ToolResult("c1", "tool", com.jobpilot.ai.ToolResultStatus.SUCCESS,
                        "工具结果".repeat(30)),
                new AgentMessage.User("第二问"),
                new AgentMessage.Assistant("第二答", List.of()),
                new AgentMessage.ToolResult("c2", "tool", com.jobpilot.ai.ToolResultStatus.SUCCESS,
                        "更多工具结果".repeat(30))
        );
        var prefixPlusLastUser = List.of(history.get(0), history.get(1), history.get(5));
        int budget = TokenEstimator.estimateAll(prefixPlusLastUser) + 6;
        ContextProperties props = new ContextProperties(budget, 24, true, 16, 8, 6, 5);

        List<AgentMessage> trimmed = assembler.trimForBudget(history, props);

        assertThat(trimmed.get(0).text()).isEqualTo("规则");
        assertThat(trimmed.get(1).text()).isEqualTo("画像");
        assertThat(trimmed).anySatisfy(m -> {
            assertThat(m).isInstanceOf(AgentMessage.User.class);
            assertThat(m.text()).isEqualTo("第二问");
        });
        assertThat(trimmed).noneMatch(m -> m.text().equals("第一问"));
        assertThat(trimmed.stream().filter(m -> m instanceof AgentMessage.System).count()).isEqualTo(2);
        assertThat(TokenEstimator.estimateAll(trimmed)).isLessThanOrEqualTo(budget);
    }

    @Test
    void trimForBudgetReturnsSameListWhenWithinBudget() {
        List<AgentMessage> history = List.of(new AgentMessage.System("规则"), new AgentMessage.User("你好"));
        assertThat(assembler.trimForBudget(history, defaults)).containsExactlyElementsOf(history);
    }
}
