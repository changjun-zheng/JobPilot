package com.jobpilot.agent.definition;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BuiltinAgentsTest {

    private final AgentCatalogConfiguration catalog = new AgentCatalogConfiguration();

    @Test
    void jobCopilotKeepsOriginalPromptContractAndAllowsTenTools() {
        AgentDefinition def = catalog.jobCopilotDefinition();

        assertThat(def.id()).isEqualTo("job_copilot");
        assertThat(def.memoryRecall()).isTrue();
        assertThat(def.maxIterations()).isNull();
        assertThat(def.maxToolCalls()).isNull();
        assertThat(def.allowedTools()).containsExactlyInAnyOrder(
                "application_create", "application_query", "application_stats", "application_update",
                "delegate_to_agent", "job_description_analyze", "job_fetch", "job_match", "job_recommend",
                "knowledge_search", "mcp_call",
                "memory_candidate_create", "profile_get", "save_jd_analysis_to_kb");
        // 原 9 条规则的关键句仍在，且追加了不可信内容规则、子 Agent 委托规则与 MCP 规则
        assertThat(def.systemPrompt())
                .contains("必须先调用 knowledge_search")
                .contains("知识库中没有找到相关依据")
                .contains("delegate_to_agent")
                .contains("mcp_call")
                .contains("profile_get")
                .contains("job_match")
                .contains("只读工具")
                .contains("待审批草稿")
                .contains("<untrusted_content");
    }

    @Test
    void memoryCuratorIsSingleToolWithTightBudget() {
        AgentDefinition def = catalog.memoryCuratorDefinition();

        assertThat(def.id()).isEqualTo("memory_curator");
        assertThat(def.allowedTools()).containsExactly("memory_candidate_create");
        assertThat(def.memoryRecall()).isFalse();
        assertThat(def.maxIterations()).isEqualTo(3);
        assertThat(def.maxToolCalls()).isEqualTo(3);
        assertThat(def.systemPrompt()).contains("待审批").contains("<untrusted_content");
    }

    @Test
    void interviewerHasNoToolsAndUntrustedRule() {
        AgentDefinition def = catalog.interviewerDefinition();

        assertThat(def.id()).isEqualTo("interviewer");
        assertThat(def.allowedTools()).isEmpty();
        assertThat(def.memoryRecall()).isTrue();
        assertThat(def.systemPrompt()).contains("只有一个疑问句").contains("<untrusted_content");
    }
}
