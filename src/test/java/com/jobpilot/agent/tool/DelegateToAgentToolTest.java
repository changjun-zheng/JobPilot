package com.jobpilot.agent.tool;

import com.jobpilot.agent.AgentRunner;
import com.jobpilot.agent.AgentTool;
import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.agent.context.ContextInputs;
import com.jobpilot.agent.definition.AgentDefinition;
import com.jobpilot.agent.definition.AgentRegistry;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.ai.ToolErrorCode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.ai.ToolResultStatus;
import com.jobpilot.common.RequestId;
import com.jobpilot.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P1 11.5b：子 Agent 委托工具——上下文隔离、递归拒绝、错误分类与 HITL 草稿透传。
 */
class DelegateToAgentToolTest {

    private static final ToolExecutionContext CONTEXT =
            new ToolExecutionContext("tenant-a", "conv-parent", "trace-parent", "call-1", ApprovalMode.AUTO);

    private AgentRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new AgentRegistry(List.of(
                new AgentDefinition("job_copilot", "求职助手", "默认", "prompt",
                        Set.of("delegate_to_agent"), true, null, null),
                new AgentDefinition("memory_curator", "记忆整理师", "记忆", "prompt",
                        Set.of("memory_candidate_create"), false, 3, 3),
                new AgentDefinition("interviewer", "模拟面试官", "面试", "prompt",
                        Set.of(), true, null, null)
        ), new AgentToolRegistry(List.of(fakeTool("delegate_to_agent"), fakeTool("memory_candidate_create"))));
        UserContext.set("tenant-a");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
        MDC.remove(RequestId.MDC_KEY);
    }

    @Test
    void delegatesSynchronouslyWithIsolatedContextAndRestoresMdc() {
        AgentRunner runner = mock(AgentRunner.class);
        when(runner.run(any(AgentRunner.RunRequest.class))).thenReturn(nestedResult(
                "memory_curator", "已整理候选记忆", FinishReason.STOP, List.of()));
        DelegateToAgentTool tool = tool(new DelegationProperties(), provider(runner));
        MDC.put(RequestId.MDC_KEY, "parent-request-id");

        ToolExecutionResult result = tool.execute(CONTEXT,
                "{\"agentId\":\"memory_curator\",\"task\":\"  整理候选记忆：偏好杭州  \",\"userId\":\"forged\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.SUCCESS);
        assertThat(result.modelText()).contains("memory_curator").contains("已整理候选记忆");
        assertThat(result.data()).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.data();
        assertThat(data).containsEntry("agentId", "memory_curator").containsEntry("finishReason", "STOP");

        ArgumentCaptor<AgentRunner.RunRequest> captor = ArgumentCaptor.forClass(AgentRunner.RunRequest.class);
        verify(runner).run(captor.capture());
        AgentRunner.RunRequest request = captor.getValue();
        assertThat(request.agentId()).isEqualTo("memory_curator");
        assertThat(request.conversationId()).isEqualTo("conv-parent");
        assertThat(request.userMessage()).isEqualTo("整理候选记忆：偏好杭州");
        assertThat(request.priorMessages()).isEmpty();
        ContextInputs context = request.context();
        assertThat(context.systemAddenda()).isEmpty();
        assertThat(context.conversationSummary()).isNull();
        assertThat(context.priorMessages()).isEmpty();
        assertThat(context.profileMemories()).isEmpty();
        assertThat(context.relatedMemories()).isEmpty();
        // 同线程调用：租户与父 MDC 都保持原值
        assertThat(UserContext.require()).isEqualTo("tenant-a");
        assertThat(MDC.get(RequestId.MDC_KEY)).isEqualTo("parent-request-id");
    }

    @Test
    void nestedDraftIdsPropagateAsPendingApprovalWithoutAutoApproving() {
        AgentRunner runner = mock(AgentRunner.class);
        when(runner.run(any(AgentRunner.RunRequest.class))).thenReturn(nestedResult(
                "memory_curator", "已生成待审批草稿", FinishReason.STOP, List.of("draft-1", "draft-2")));
        DelegateToAgentTool tool = tool(new DelegationProperties(), provider(runner));

        ToolExecutionResult result = tool.execute(CONTEXT,
                "{\"agentId\":\"memory_curator\",\"task\":\"整理候选记忆\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.PENDING_APPROVAL);
        assertThat(result.citations()).isEmpty();
        assertThat(result.modelText()).contains("待审批").contains("已生成待审批草稿");
        assertThat(result.data()).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.data();
        assertThat(data)
                .containsEntry("draftId", "draft-1")
                .containsEntry("draftIds", List.of("draft-1", "draft-2"))
                .containsEntry("delegatedAgentId", "memory_curator");
    }

    @Test
    void invalidArgumentsFailWithoutCallingRunner() {
        AgentRunner runner = mock(AgentRunner.class);
        DelegateToAgentTool tool = tool(new DelegationProperties(), provider(runner));

        assertThat(tool.execute(CONTEXT, "not-json").errorCode()).isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(tool.execute(CONTEXT, "[]").status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(tool.execute(CONTEXT, "{}").errorCode()).isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(tool.execute(CONTEXT, "{\"agentId\":\"memory_curator\"}").errorCode())
                .isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(tool.execute(CONTEXT, "{\"agentId\":\"memory_curator\",\"task\":\"   \"}").errorCode())
                .isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(tool.execute(CONTEXT, "{\"task\":\"整理\"}").errorCode())
                .isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);

        DelegationProperties shortProps = new DelegationProperties();
        shortProps.setMaxTaskChars(5);
        DelegateToAgentTool shortTool = tool(shortProps, provider(runner));
        ToolExecutionResult tooLong = shortTool.execute(CONTEXT,
                "{\"agentId\":\"memory_curator\",\"task\":\"一二三四五六\"}");
        assertThat(tooLong.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(tooLong.errorCode()).isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(tooLong.modelText()).contains("上限 5");

        verify(runner, never()).run(any(AgentRunner.RunRequest.class));
    }

    @Test
    void unknownTargetReturnsNotFound() {
        AgentRunner runner = mock(AgentRunner.class);
        DelegateToAgentTool tool = tool(new DelegationProperties(), provider(runner));

        ToolExecutionResult result = tool.execute(CONTEXT,
                "{\"agentId\":\"ghost\",\"task\":\"整理\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.NOT_FOUND);
        verify(runner, never()).run(any(AgentRunner.RunRequest.class));
    }

    @Test
    void recursiveOrSelfTargetIsRejectedBeforeRunning() {
        AgentRunner runner = mock(AgentRunner.class);
        DelegateToAgentTool tool = tool(new DelegationProperties(), provider(runner));

        ToolExecutionResult result = tool.execute(CONTEXT,
                "{\"agentId\":\"job_copilot\",\"task\":\"再委托一层\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(result.modelText()).contains("递归");
        verify(runner, never()).run(any(AgentRunner.RunRequest.class));
    }

    @Test
    void disabledDelegationReturnsNonRetryableFailureWithoutCallingRunner() {
        AgentRunner runner = mock(AgentRunner.class);
        DelegationProperties props = new DelegationProperties();
        props.setEnabled(false);
        DelegateToAgentTool tool = tool(props, provider(runner));

        ToolExecutionResult result = tool.execute(CONTEXT,
                "{\"agentId\":\"interviewer\",\"task\":\"出一道 Java 集合面试题\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(result.retryable()).isFalse();
        assertThat(result.modelText()).contains("禁用");
        verify(runner, never()).run(any(AgentRunner.RunRequest.class));
    }

    @Test
    void nestedRunnerExceptionIsCaughtAsRetryableFailureAndRestoresMdc() {
        AgentRunner runner = mock(AgentRunner.class);
        when(runner.run(any(AgentRunner.RunRequest.class))).thenThrow(new IllegalStateException("boom"));
        DelegateToAgentTool tool = tool(new DelegationProperties(), provider(runner));
        MDC.put(RequestId.MDC_KEY, "parent-request-id");

        ToolExecutionResult result = tool.execute(CONTEXT,
                "{\"agentId\":\"memory_curator\",\"task\":\"整理候选记忆\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.TOOL_FAILED);
        assertThat(result.retryable()).isTrue();
        assertThat(result.modelText()).contains("boom");
        assertThat(MDC.get(RequestId.MDC_KEY)).isEqualTo("parent-request-id");
    }

    @Test
    void nestedErrorFinishReasonMapsToFailedRetryableResult() {
        AgentRunner runner = mock(AgentRunner.class);
        when(runner.run(any(AgentRunner.RunRequest.class))).thenReturn(nestedResult(
                "interviewer", "模型调用失败，请稍后重试。", FinishReason.ERROR, List.of()));
        DelegateToAgentTool tool = tool(new DelegationProperties(), provider(runner));

        ToolExecutionResult result = tool.execute(CONTEXT,
                "{\"agentId\":\"interviewer\",\"task\":\"出一道题\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.TOOL_FAILED);
        assertThat(result.retryable()).isTrue();
        assertThat(result.modelText()).contains("子 Agent 执行失败");
    }

    @Test
    void providerFailureIsCaughtAsFailedResult() {
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRunner> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenThrow(new IllegalStateException("runner unavailable"));
        DelegateToAgentTool tool = new DelegateToAgentTool(
                new DelegationProperties(), provider, provider(registry));

        ToolExecutionResult result = tool.execute(CONTEXT,
                "{\"agentId\":\"memory_curator\",\"task\":\"整理\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.TOOL_FAILED);
        assertThat(result.retryable()).isTrue();
    }

    @Test
    void metadataExposesSchemaKeywordsAndAutoApproval() {
        DelegateToAgentTool tool = tool(new DelegationProperties(), provider(mock(AgentRunner.class)));

        assertThat(tool.name()).isEqualTo("delegate_to_agent");
        assertThat(tool.approvalMode()).isEqualTo(ApprovalMode.AUTO);
        assertThat(tool.inputSchema()).contains("\"agentId\"").contains("\"task\"");
        assertThat(tool.keywords()).contains("委托").contains("模拟面试").contains("面试题");
        assertThat(tool.alwaysInclude()).isFalse();
        assertThat(tool.description()).contains("memory_curator").contains("interviewer");
    }

    private DelegateToAgentTool tool(DelegationProperties props, ObjectProvider<AgentRunner> provider) {
        return new DelegateToAgentTool(props, provider, provider(registry));
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(bean);
        return provider;
    }

    private static AgentRunner.RunResult nestedResult(String agentId, String answer,
                                                      FinishReason reason, List<String> draftIds) {
        return new AgentRunner.RunResult("nested-trace", "conv-parent", agentId, answer, reason,
                List.of(), draftIds, List.of(), List.of());
    }

    private static AgentTool fakeTool(String name) {
        return new AgentTool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return name;
            }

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
        };
    }
}
