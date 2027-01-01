package com.jobpilot.agent.definition;

import com.jobpilot.agent.AgentTool;
import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRegistryTest {

    @Test
    void duplicateIdFailsFastAtConstruction() {
        assertThatThrownBy(() -> new AgentRegistry(List.of(
                def("dup", Set.of(), null, null),
                def("dup", Set.of(), null, null)
        ), new AgentToolRegistry(List.of()))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("重复");
    }

    @Test
    void unknownAllowedToolFailsFastAtConstruction() {
        assertThatThrownBy(() -> new AgentRegistry(
                List.of(def("broken", Set.of("no_such_tool"), null, null)),
                new AgentToolRegistry(List.of()))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no_such_tool");
    }

    @Test
    void invalidIdIsRejectedByDefinition() {
        assertThatThrownBy(() -> new AgentDefinition("Bad-Id", "x", "d", "p", Set.of(), false, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AgentDefinition(null, "x", "d", "p", Set.of(), false, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requireUnknownGivesBadRequestWithAllowedValues() {
        AgentRegistry registry = new AgentRegistry(
                List.of(def("a_agent", Set.of(), null, null)),
                new AgentToolRegistry(List.of()));

        assertThatThrownBy(() -> registry.require("ghost"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("ghost").contains("a_agent");
                });
        assertThatThrownBy(() -> registry.require(" ")).isInstanceOf(ApiException.class);
    }

    @Test
    void listIsSortedByIdAndFindReturnsEmptyForUnknown() {
        AgentRegistry registry = new AgentRegistry(List.of(
                def("zzz", Set.of(), null, null),
                def("aaa", Set.of(), null, null),
                def("mmm", Set.of(), null, null)
        ), new AgentToolRegistry(List.of()));

        assertThat(registry.list()).extracting(AgentDefinition::id)
                .containsExactly("aaa", "mmm", "zzz");
        assertThat(registry.find("aaa")).isPresent();
        assertThat(registry.find("nope")).isEmpty();
        assertThat(registry.find(null)).isEmpty();
    }

    @Test
    void definitionCopiesAllowedToolsAndKeepsNullableBudgets() {
        AgentDefinition d = def("x", Set.of("echo"), null, null);
        assertThat(d.allowedTools()).containsExactly("echo");
        assertThat(d.maxIterations()).isNull();
        assertThat(d.maxToolCalls()).isNull();
    }

    private AgentDefinition def(String id, Set<String> tools, Integer maxIterations, Integer maxToolCalls) {
        return new AgentDefinition(id, "显示名", "描述", "system prompt", tools, false, maxIterations, maxToolCalls);
    }

    @Test
    void registryAcceptsDefinitionReferencingRegisteredTool() {
        AgentTool echo = new AgentTool() {
            @Override public String name() { return "echo"; }
            @Override public String description() { return "echo"; }
            @Override public String inputSchema() { return "{}"; }
            @Override public ApprovalMode approvalMode() { return ApprovalMode.AUTO; }
            @Override public ToolExecutionResult execute(ToolExecutionContext c, String a) {
                return ToolExecutionResult.success(c.callId(), name(), "ok", null);
            }
        };
        AgentRegistry registry = new AgentRegistry(
                List.of(def("x", Set.of("echo"), null, null)),
                new AgentToolRegistry(List.of(echo)));
        assertThat(registry.require("x").allowedTools()).containsExactly("echo");
    }
}
