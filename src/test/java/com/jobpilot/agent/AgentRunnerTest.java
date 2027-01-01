package com.jobpilot.agent;

import com.jobpilot.agent.definition.AgentRegistry;
import com.jobpilot.agent.stream.AgentRunSink;
import com.jobpilot.agent.tool.ToolResultLimitProperties;
import com.jobpilot.agent.tool.ToolSelectionProperties;
import com.jobpilot.agent.tool.ToolSelector;
import com.jobpilot.agent.context.ContextAssembler;
import com.jobpilot.agent.context.ContextProperties;
import com.jobpilot.agent.guard.GuardrailProperties;
import com.jobpilot.agent.guard.OutputGuardrail;
import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatDeltaListener;
import com.jobpilot.ai.ChatPort;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.ai.Citation;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.ai.ToolCall;
import com.jobpilot.ai.ToolDefinition;
import com.jobpilot.ai.ToolErrorCode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.common.UnauthorizedException;
import com.jobpilot.config.AgentProperties;
import com.jobpilot.security.UserContext;
import com.jobpilot.usage.UsageRecorder;
import com.jobpilot.usage.UsageScenario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ReAct 循环的行为约定（ARCHITECTURE.md §6）。
 * 全部用 mock ChatPort，不依赖 Ollama / MySQL。
 */
class AgentRunnerTest {

    private ChatPort chatPort;
    private AgentToolRegistry registry;
    private AgentTraceRecorder traceRecorder;
    private UsageRecorder usageRecorder;
    private AgentRunner runner;

    private static final String TENANT = "tenant-a";

    @BeforeEach
    void setUp() {
        chatPort = mock(ChatPort.class);
        registry = new AgentToolRegistry(List.of());
        traceRecorder = mock(AgentTraceRecorder.class);
        usageRecorder = mock(UsageRecorder.class);
        runner = newRunner(5, 8, 1);
        UserContext.set(TENANT);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private AgentRunner newRunner(int maxIterations, int maxToolCalls, int retry) {
        return newRunner(registry, maxIterations, maxToolCalls, retry);
    }

    private AgentRunner newRunner(AgentToolRegistry toolRegistry, int maxIterations, int maxToolCalls, int retry) {
        AgentProperties props = new AgentProperties(maxIterations, maxToolCalls,
                Duration.ofSeconds(2), retry, null, 0.2, 1024, "local");
        return new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder, props,
                registryAllowing(toolRegistry));
    }

    /** 测试用注册表：默认 job_copilot 允许传入工具列表里的全部工具名 */
    private AgentRegistry registryAllowing(AgentToolRegistry toolRegistry, String... allowedTools) {
        var definition = new com.jobpilot.agent.definition.AgentDefinition(
                "job_copilot", "测试助手", "测试定义", "测试 system prompt",
                allowedTools.length == 0 ? java.util.Set.of() : java.util.Set.of(allowedTools),
                false, null, null);
        return new AgentRegistry(List.of(definition), toolRegistry);
    }

    // ── 终止条件 ────────────────────────────────────────────────

    @Test
    void answersDirectlyWhenModelRequestsNoTools() {
        when(chatPort.chat(any())).thenReturn(completion("直接回答", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "你好"));

        assertThat(result.answer()).isEqualTo("直接回答");
        assertThat(result.finishReason()).isEqualTo(FinishReason.STOP);
        assertThat(result.steps()).hasSize(1);
        assertThat(result.steps().get(0).kind()).isEqualTo("model");
    }

    @Test
    void executesToolThenContinuesToFinalAnswer() {
        RecordingTool tool = new RecordingTool("knowledge_search", "搜到了证据");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(5, 8, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                registryAllowing(toolRegistry, "knowledge_search"));
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("call-1", "knowledge_search", "{}"))
                .thenReturn(completion("最终答案", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "我的项目经验？"));

        assertThat(result.answer()).isEqualTo("最终答案");
        assertThat(result.steps()).extracting(AgentRunner.Step::kind)
                .containsExactly("model", "tool", "model");
        assertThat(tool.lastContext.userId()).isEqualTo(TENANT);
    }

    @Test
    void stopsAtMaxIterationsWhenModelKeepsRequestingTools() {
        RecordingTool tool = new RecordingTool("loop", "还是调工具");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(3, 100, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                registryAllowing(toolRegistry, "loop"));
        java.util.concurrent.atomic.AtomicInteger callSeq = new java.util.concurrent.atomic.AtomicInteger();
        when(chatPort.chat(any())).thenAnswer(inv ->
                toolCallCompletion("c", "loop", "{\"i\":" + callSeq.incrementAndGet() + "}"));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "循环"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.BUDGET_EXHAUSTED);
        assertThat(result.answer()).contains("最大迭代次数");
        assertThat(tool.callCount.get()).isEqualTo(3);
    }

    @Test
    void stopsWhenToolCallBudgetExhaustedAndSkipsTheRemainingTool() {
        RecordingTool tool = new RecordingTool("multi", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(10, 2, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                registryAllowing(toolRegistry, "multi"));
        // 模型一轮请求 3 个工具，但预算只有 2 → 第三个不得执行
        when(chatPort.chat(any())).thenReturn(new ChatCompletion("",
                List.of(new ToolCall("c1", "multi", "{}"),
                        new ToolCall("c2", "multi", "{}"),
                        new ToolCall("c3", "multi", "{}")),
                FinishReason.TOOL_CALLS, null, "test", "test"));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "多工具"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.BUDGET_EXHAUSTED);
        assertThat(tool.callCount.get()).isEqualTo(2);
    }

    // ── 异常不得外抛（ARCHITECTURE §6）──────────────────────────

    @Test
    void toolFailureBecomesStructuredResultAndDoesNotEscapeRun() {
        AgentTool exploding = new AgentTool() {
            @Override
            public String name() {
                return "boom";
            }

            @Override
            public String description() {
                return "总是抛异常";
            }

            @Override
            public String inputSchema() {
                return "{}";
            }

            @Override
            public com.jobpilot.ai.ApprovalMode approvalMode() {
                return com.jobpilot.ai.ApprovalMode.AUTO;
            }

            @Override
            public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
                throw new IllegalStateException("数据库炸了");
            }
        };
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(exploding));
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(5, 8, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                registryAllowing(toolRegistry, "boom"));
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "boom", "{}"))
                .thenReturn(completion("我无法完成该操作", List.of()));

        // 关键断言：run 正常返回，异常没有穿透
        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "触发异常"));

        assertThat(result.answer()).isEqualTo("我无法完成该操作");
        assertThat(result.steps()).extracting(AgentRunner.Step::status)
                .contains("failed");
    }

    @Test
    void unknownToolBecomesFailedResultRatherThanException() {
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "does_not_exist", "{}"))
                .thenReturn(completion("抱歉", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "调不存在"));

        assertThat(result.steps()).anySatisfy(step -> {
            assertThat(step.name()).isEqualTo("does_not_exist");
            assertThat(step.status()).isEqualTo("failed");
        });
    }

    @Test
    void modelFailureEndsRunWithErrorInsteadOfThrowing() {
        when(chatPort.chat(any())).thenThrow(new IllegalStateException("Ollama 离线"));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "问一句"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.ERROR);
        assertThat(result.answer()).contains("模型调用失败");
    }

    @Test
    void retriesModelCallExactlyOnceThenGivesUp() {
        when(chatPort.chat(any())).thenThrow(new IllegalStateException("失败"));

        runner.run(new AgentRunner.RunRequest("conv-1", "问一句"));

        // llmRetry=1 → 首次 + 1 次重试 = 恰好 2 次
        verify(chatPort, times(2)).chat(any());
    }

    // ── 用量计量（I-3c，PRD-FP-10）──────────────────────────────

    @Test
    void recordsLlmUsagePerModelCallPlusOneAgentRunRow() {
        when(chatPort.chat(any())).thenReturn(new ChatCompletion("直接回答", List.of(),
                FinishReason.STOP, new com.jobpilot.ai.TokenUsage(3, 5), "test", "qwen2.5:3b"));

        runner.run(new AgentRunner.RunRequest("conv-1", "你好"));

        // 每次模型调用一行（tokens 透传供应商返回值），外加每 run 一行汇总
        verify(usageRecorder).recordLlmCall(eq(TENANT), eq(UsageScenario.AGENT), eq("qwen2.5:3b"),
                eq(new com.jobpilot.ai.TokenUsage(3, 5)), eq(true), anyString());
        verify(usageRecorder).recordAgentRun(eq(TENANT), eq("qwen2.5:3b"), eq(1), eq(0), eq(true), anyString());
    }

    @Test
    void failedModelCallRecordsFailedUsageRowWithoutTokens() {
        when(chatPort.chat(any())).thenThrow(new IllegalStateException("Ollama 离线"));

        runner.run(new AgentRunner.RunRequest("conv-1", "问一句"));

        // 调用确实发生 → FAILED 行；消耗不可知 → usage 为 null（不得编 0）
        verify(usageRecorder).recordLlmCall(eq(TENANT), eq(UsageScenario.AGENT),
                isNull(), isNull(), eq(false), anyString());
        verify(usageRecorder).recordAgentRun(eq(TENANT), isNull(), eq(1), eq(0), eq(false), anyString());
    }

    // ── HITL：不在环上等（ARCHITECTURE §4.4）──────────────────

    @Test
    void pendingApprovalEndsRunWithoutAnotherModelCall() {
        AgentTool approvalTool = new AgentTool() {
            @Override
            public String name() {
                return "save_it";
            }

            @Override
            public String description() {
                return "写入类工具";
            }

            @Override
            public String inputSchema() {
                return "{}";
            }

            @Override
            public com.jobpilot.ai.ApprovalMode approvalMode() {
                return com.jobpilot.ai.ApprovalMode.REQUIRE_APPROVAL;
            }

            @Override
            public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
                return ToolExecutionResult.pendingApproval(context.callId(), name(), "已生成待审批草稿",
                        java.util.Map.of("draftId", "draft-123"));
            }
        };
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(approvalTool));
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(5, 8, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                registryAllowing(toolRegistry, "save_it"));
        when(chatPort.chat(any())).thenReturn(toolCallCompletion("c1", "save_it", "{}"));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "保存它"));

        // 只调了一次模型：草稿产生后立即结束，不再让模型接着说话
        verify(chatPort, times(1)).chat(any());
        assertThat(result.draftIds()).containsExactly("draft-123");
        assertThat(result.answer()).contains("待审批");
    }

    // ── 租户：未认证即失败，且绝不碰 ChatPort ──────────────────

    @Test
    void unauthenticatedRunFailsBeforeTouchingChatPort() {
        UserContext.clear();

        assertThatThrownBy(() -> runner.run(new AgentRunner.RunRequest("conv-1", "你好")))
                .isInstanceOf(UnauthorizedException.class);

        verify(chatPort, org.mockito.Mockito.never()).chat(any());
    }

    @Test
    void toolReceivesTenantFromContextNotFromArguments() {
        RecordingTool tool = new RecordingTool("echo", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(5, 8, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                registryAllowing(toolRegistry, "echo"));
        // 模型在参数里塞了一个 userId，runner 注入的仍必须是认证上下文的租户
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "echo", "{\"userId\":\"victim-tenant\"}"))
                .thenReturn(completion("done", List.of()));

        runner.run(new AgentRunner.RunRequest("conv-1", "带伪造参数"));

        assertThat(tool.lastContext.userId()).isEqualTo(TENANT);
    }

    // ── 跨 run 上下文（I-4）─────────────────────────────────────

    @Test
    void priorMessagesAreSplicedBetweenSystemAndCurrentUserMessage() {
        when(chatPort.chat(any())).thenReturn(completion("答", List.of()));

        List<AgentMessage> prior = List.of(
                new AgentMessage.User("上一轮的问题"),
                new AgentMessage.Assistant("上一轮的回答", List.of()));
        runner.run(new AgentRunner.RunRequest("conv-1", "这一轮的问题", prior));

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort).chat(captor.capture());
        List<AgentMessage> sent = captor.getValue().messages();
        assertThat(sent).hasSize(4);
        assertThat(sent.get(0)).isInstanceOf(AgentMessage.System.class);
        assertThat(sent.get(1).text()).isEqualTo("上一轮的问题");
        assertThat(sent.get(2).text()).isEqualTo("上一轮的回答");
        assertThat(sent.get(3)).isInstanceOf(AgentMessage.User.class);
        assertThat(sent.get(3).text()).isEqualTo("这一轮的问题");
    }

    @Test
    void contextCompactionKeepsTheSystemMessageAndRecordsCompactionStep() {
        RecordingTool tool = new RecordingTool("loop", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        AgentProperties props = new AgentProperties(40, 100, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local");
        // P0-b：按 token 预算裁剪（默认 6000 太宽松，这里用 300 强制触发二次裁剪）
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder, props,
                registryAllowing(toolRegistry, "loop"), new com.jobpilot.agent.context.ContextAssembler(),
                new com.jobpilot.agent.context.ContextProperties(300, 24, true, 16, 8, 6, 5));
        java.util.concurrent.atomic.AtomicInteger compactionSeq = new java.util.concurrent.atomic.AtomicInteger();
        when(chatPort.chat(any())).thenAnswer(inv ->
                toolCallCompletion("c", "loop", "{\"i\":" + compactionSeq.incrementAndGet() + "}"));

        runner.run(new AgentRunner.RunRequest("conv-1", "循环"));

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort, org.mockito.Mockito.atLeast(2)).chat(captor.capture());
        ChatRequest last = captor.getAllValues().get(captor.getAllValues().size() - 1);
        // 任何截断都不得丢规则 System 与本轮 User；循环末尾允许是 ToolResult
        assertThat(last.messages().get(0)).isInstanceOf(AgentMessage.System.class);
        assertThat(last.messages().size()).isLessThan(60);
        assertThat(last.messages()).anySatisfy(m -> {
            assertThat(m).isInstanceOf(AgentMessage.User.class);
            assertThat(m.text()).isEqualTo("循环");
        });
        assertThat(last.messages().get(last.messages().size() - 1))
                .isInstanceOf(AgentMessage.ToolResult.class);
        verify(traceRecorder, org.mockito.Mockito.atLeastOnce()).step(anyString(), eq(TENANT), anyInt(),
                eq("system"), eq("context-compaction"), eq("ok"), anyLong(), anyString(),
                org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.isNull());
    }

    @Test
    void contextInputsAreAssembledIntoModelHistory() {
        when(chatPort.chat(any())).thenReturn(completion("答", List.of()));
        var inputs = new com.jobpilot.agent.context.ContextInputs(
                List.of("<untrusted_content tool=\"x\">材料</untrusted_content>"),
                "旧摘要",
                List.of(new AgentMessage.User("上一轮")),
                List.of(new com.jobpilot.agent.context.MemoryItem("JOB_PREFERENCE", "偏好后端", null)),
                List.of(new com.jobpilot.agent.context.MemoryItem("INTERVIEW_WEAKNESS", "并发弱", "多练"))
        );

        runner.run(new AgentRunner.RunRequest("job_copilot", "conv-1", "现在", List.of(), inputs));

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort).chat(captor.capture());
        List<AgentMessage> sent = captor.getValue().messages();
        assertThat(sent).hasSize(7); // L1 + 画像 + 摘要 + 相关记忆 + addenda + 窗口(1) + 本轮 User
        assertThat(sent.get(1).text()).contains("偏好后端");
        assertThat(sent.get(2).text()).contains("旧摘要");
        assertThat(sent.get(3).text()).contains("并发弱");
        assertThat(sent.get(4).text()).contains("untrusted_content");
        assertThat(sent.get(5).text()).isEqualTo("上一轮");
        assertThat(sent.get(6)).isInstanceOf(AgentMessage.User.class);
    }

    // ── P0-a：定义驱动（prompt / 工具白名单 / 预算）──────────────

    @Test
    void definitionPromptAndWhitelistDriveTheModelRequest() {
        RecordingTool allowed = new RecordingTool("knowledge_search", "证据");
        RecordingTool other = new RecordingTool("memory_candidate_create", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(allowed, other));
        AgentRegistry agentRegistry = new AgentRegistry(List.of(
                new com.jobpilot.agent.definition.AgentDefinition(
                        "custom_agent", "自定义", "d", "你是一个定制助手。",
                        java.util.Set.of("knowledge_search"), false, 2, 4)
        ), toolRegistry);
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(9, 9, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                agentRegistry);
        when(chatPort.chat(any())).thenReturn(completion("答", List.of()));

        AgentRunner.RunResult result = runner.run(
                new AgentRunner.RunRequest("custom_agent", "conv-1", "你好"));

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort).chat(captor.capture());
        assertThat(captor.getValue().messages().get(0).text()).isEqualTo("你是一个定制助手。");
        assertThat(captor.getValue().tools()).extracting(ToolDefinition::name)
                .containsExactly("knowledge_search");
        assertThat(result.agentId()).isEqualTo("custom_agent");
    }

    @Test
    void toolOutsideWhitelistIsNeverExecutedAndReturnsUnavailable() {
        RecordingTool registered = new RecordingTool("secret_tool", "不该被调");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(registered));
        AgentRegistry agentRegistry = registryWithDefinition("job_copilot", toolRegistry);
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(5, 8, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                agentRegistry);
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "secret_tool", "{}"))
                .thenReturn(completion("抱歉", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "调别的 Agent 工具"));

        assertThat(registered.callCount.get()).isZero();
        assertThat(result.steps()).anySatisfy(step -> {
            assertThat(step.kind()).isEqualTo("tool");
            assertThat(step.name()).isEqualTo("secret_tool");
            assertThat(step.status()).isEqualTo("failed");
        });
    }

    @Test
    void definitionBudgetOverridesGlobalProperties() {
        RecordingTool tool = new RecordingTool("loop", "still");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        AgentRegistry agentRegistry = new AgentRegistry(List.of(
                new com.jobpilot.agent.definition.AgentDefinition(
                        "small_budget", "小预算", "d", "prompt",
                        java.util.Set.of("loop"), false, 2, 10)
        ), toolRegistry);
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(50, 100, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                agentRegistry);
        when(chatPort.chat(any())).thenReturn(toolCallCompletion("c", "loop", "{}"));

        AgentRunner.RunResult result = runner.run(
                new AgentRunner.RunRequest("small_budget", "conv-1", "循环"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.BUDGET_EXHAUSTED);
        assertThat(result.answer()).contains("最大迭代次数 2");
        assertThat(tool.callCount.get()).isEqualTo(2);
    }

    // ── P0-d：不可信包裹 / 引用重排 / 输出护栏 ──────────────────

    @Test
    void toolResultsAreWrappedAndCitationNumbersContinueAcrossCalls() {
        SequencedCitedTool citedTool = new SequencedCitedTool();
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(citedTool));
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(5, 8, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                registryAllowing(toolRegistry, "knowledge_search"));
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "knowledge_search", "{}"))
                .thenReturn(toolCallCompletion("c2", "knowledge_search", "{}"))
                .thenReturn(completion("结论 [4]", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "比较两份材料"));

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort, times(3)).chat(captor.capture());
        List<ChatRequest> requests = captor.getAllValues();
        // 第二次模型请求：首次工具结果已包裹且编号从 [1] 起
        AgentMessage firstToolResult = requests.get(1).messages().get(requests.get(1).messages().size() - 1);
        assertThat(firstToolResult).isInstanceOf(AgentMessage.ToolResult.class);
        assertThat(firstToolResult.text())
                .startsWith("<untrusted_content tool=\"knowledge_search\">")
                .contains("[1] 证据A")
                .contains("[3] 证据C")
                .contains("正文 [9] 保留")
                .endsWith("</untrusted_content>");
        // 第三次模型请求：第二次工具结果行首 [1][2] 接续为 [4][5]，正文 [9] 不改写
        AgentMessage secondToolResult = requests.get(2).messages().get(requests.get(2).messages().size() - 1);
        assertThat(secondToolResult.text())
                .startsWith("<untrusted_content tool=\"knowledge_search\">")
                .contains("[4] 证据D")
                .contains("[5] 证据E")
                .contains("正文 [9] 保留")
                .doesNotContain("[1] 证据D");
        assertThat(result.citations()).extracting(Citation::documentId)
                .containsExactly("a", "b", "c", "d", "e");
        assertThat(result.answer()).isEqualTo("结论 [4]");
    }

    @Test
    void finalAnswerIsSanitizedAndGuardrailEventRecorded() {
        when(chatPort.chat(any())).thenReturn(completion("请参考 [5] 的说法", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "给个结论"));

        assertThat(result.answer()).isEqualTo("请参考 [?] 的说法");
        assertThat(result.guardrailEvents()).singleElement()
                .satisfies(e -> assertThat(e.rule()).isEqualTo("citation-invalid"));
        assertThat(stepNames()).contains("output-guardrail");
    }

    @Test
    void cannedErrorAnswerIsNotSanitizedOrLoggedAsGuardrailStep() {
        when(chatPort.chat(any())).thenThrow(new IllegalStateException("Ollama 离线"));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "问一句"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.ERROR);
        assertThat(result.guardrailEvents()).isEmpty();
        assertThat(stepNames()).doesNotContain("output-guardrail");
    }

    // ── P0-e：流式运行事件 ──────────────────────────────────────

    @Test
    void syncPathUsesSingleArgChatPortOnly() {
        when(chatPort.chat(any())).thenReturn(completion("同步回答", List.of()));

        runner.run(new AgentRunner.RunRequest("conv-1", "你好"));

        verify(chatPort).chat(any());
        verify(chatPort, org.mockito.Mockito.never()).chat(any(), any(ChatDeltaListener.class));
    }

    @Test
    void streamingRunEmitsStartDeltaStepAndDoneInOrderAndUsesTwoArgPort() {
        RecordingTool tool = new RecordingTool("echo", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        runner = new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder,
                new AgentProperties(5, 8, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local"),
                registryAllowing(toolRegistry, "echo"));
        when(chatPort.chat(any(), any(ChatDeltaListener.class)))
                .thenAnswer(invocation -> {
                    ChatDeltaListener listener = invocation.getArgument(1);
                    listener.onDelta("先");
                    return toolCallCompletion("c1", "echo", "{}");
                })
                .thenAnswer(invocation -> {
                    ChatDeltaListener listener = invocation.getArgument(1);
                    listener.onDelta("最终");
                    listener.onDelta("答案");
                    return completion("最终答案", List.of());
                });
        List<String> events = new ArrayList<>();
        AgentRunSink sink = new AgentRunSink() {
            @Override
            public boolean isStreaming() {
                return true;
            }

            @Override
            public void onStart(String traceId, String conversationId, String agentId) {
                events.add("start:" + conversationId + ":" + agentId);
            }

            @Override
            public void onDelta(String text) {
                events.add("delta:" + text);
            }

            @Override
            public void onStep(AgentRunner.Step step) {
                events.add("step:" + step.kind() + ":" + step.name());
            }

            @Override
            public void onDone(AgentRunner.RunResult result) {
                events.add("done:" + result.answer());
            }

            @Override
            public void onError(String code, String message) {
                events.add("error:" + code);
            }
        };

        AgentRunner.RunResult result = runner.run(
                new AgentRunner.RunRequest("conv-1", "用一次工具"), sink);

        assertThat(result.answer()).isEqualTo("最终答案");
        assertThat(events).containsExactly(
                "start:conv-1:job_copilot",
                "delta:先",
                "step:model:chat",
                "step:tool:echo",
                "delta:最终",
                "delta:答案",
                "step:model:chat",
                "done:最终答案");
        verify(chatPort, times(2)).chat(any(), any(ChatDeltaListener.class));
        verify(chatPort, org.mockito.Mockito.never()).chat(any());
    }

    @Test
    void streamingRunEmitsWholeAnswerAsSingleDeltaWhenPortHasNoIncrementalSupport() {
        ChatPort legacyPort = request -> completion("完整答案", List.of());
        AgentProperties props = new AgentProperties(5, 8, Duration.ofSeconds(2), 1, null, 0.2, 1024, "local");
        runner = new AgentRunner(legacyPort, new AgentToolRegistry(List.of()),
                traceRecorder, usageRecorder, props, registryAllowing(new AgentToolRegistry(List.of())));
        List<String> deltas = new ArrayList<>();
        AgentRunSink sink = new RecordingSink(true, deltas, new ArrayList<>(), new ArrayList<>());

        AgentRunner.RunResult result = runner.run(
                new AgentRunner.RunRequest("conv-1", "你好"), sink);

        assertThat(result.answer()).isEqualTo("完整答案");
        assertThat(deltas).containsExactly("完整答案");
    }

    // ── P1 动态工具裁剪 ────────────────────────────────────────

    @Test
    void pruningOffersSelectedToolsOncePerRunAndRecordsTrace() {
        List<SelectableTool> tools = new ArrayList<>();
        tools.add(new SelectableTool("tool_a", "desc a", List.of(), false));
        tools.add(new SelectableTool("tool_b", "desc b", List.of("多少家", "一共"), false));
        tools.add(new SelectableTool("tool_c", "desc c", List.of(), false));
        tools.add(new SelectableTool("tool_d", "desc d", List.of(), false));
        tools.add(new SelectableTool("tool_e", "desc e", List.of(), false));
        tools.add(new SelectableTool("tool_f", "desc f", List.of(), false));
        tools.add(new SelectableTool("knowledge_search", "检索知识库", List.of(), true));
        AgentToolRegistry toolRegistry = new AgentToolRegistry(new ArrayList<>(tools));
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(),
                "tool_a", "tool_b", "tool_c", "tool_d", "tool_e", "tool_f", "knowledge_search");
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "tool_b", "{}"))
                .thenReturn(completion("最终答案", List.of()));

        AgentRunner.RunResult result = runner.run(
                new AgentRunner.RunRequest("conv-1", "我一共投了多少家公司"));

        assertThat(result.answer()).isEqualTo("最终答案");
        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort, times(2)).chat(captor.capture());
        List<List<String>> offeredPerCall = captor.getAllValues().stream()
                .map(req -> req.tools().stream().map(ToolDefinition::name).toList())
                .toList();
        assertThat(offeredPerCall).hasSize(2);
        assertThat(offeredPerCall.get(0)).hasSize(6)
                .contains("knowledge_search", "tool_b")
                .doesNotContain("tool_f");
        assertThat(offeredPerCall.get(1)).containsExactlyElementsOf(offeredPerCall.get(0));
        assertThat(stepNames()).contains("tool-selection");
        String selectionSummary = org.mockito.Mockito.mockingDetails(traceRecorder).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("step"))
                .filter(inv -> "tool-selection".equals(inv.getArgument(4)))
                .map(inv -> java.util.Objects.toString(inv.getArgument(7), ""))
                .findFirst().orElse("");
        assertThat(selectionSummary).contains("selected=6").contains("dropped=tool_f")
                .doesNotContain("投了多少家公司");
    }

    @Test
    void noPruningWithinLimitDoesNotRecordToolSelectionTrace() {
        SelectableTool a = new SelectableTool("tool_a", "desc a", List.of(), false);
        SelectableTool b = new SelectableTool("tool_b", "desc b", List.of(), false);
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(a, b));
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(), "tool_a", "tool_b");
        when(chatPort.chat(any())).thenReturn(completion("直接回答", List.of()));

        runner.run(new AgentRunner.RunRequest("conv-1", "随便问问"));

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort).chat(captor.capture());
        assertThat(captor.getValue().tools()).extracting(ToolDefinition::name)
                .containsExactly("tool_a", "tool_b");
        assertThat(stepNames()).doesNotContain("tool-selection");
    }

    @Test
    void disabledToolSelectionOffersAllWhitelistedTools() {
        List<SelectableTool> tools = new ArrayList<>();
        for (String name : List.of("tool_a", "tool_b", "tool_c", "tool_d")) {
            tools.add(new SelectableTool(name, "desc", List.of(), false));
        }
        AgentToolRegistry toolRegistry = new AgentToolRegistry(new ArrayList<>(tools));
        ToolSelectionProperties disabled = new ToolSelectionProperties();
        disabled.setEnabled(false);
        disabled.setMaxTools(2);
        runner = newSelectionRunner(toolRegistry, disabled, "tool_a", "tool_b", "tool_c", "tool_d");
        when(chatPort.chat(any())).thenReturn(completion("直接回答", List.of()));

        runner.run(new AgentRunner.RunRequest("conv-1", "随便问问"));

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort).chat(captor.capture());
        assertThat(captor.getValue().tools()).extracting(ToolDefinition::name)
                .containsExactly("tool_a", "tool_b", "tool_c", "tool_d");
        assertThat(stepNames()).doesNotContain("tool-selection");
    }

    @Test
    void unlistedToolStillRejectedWhenSelectionIsEnabled() {
        List<SelectableTool> tools = new ArrayList<>();
        tools.add(new SelectableTool("forbidden_tool", "禁止工具", List.of("forbidden"), false));
        for (String name : List.of("tool_a", "tool_b", "tool_c", "tool_d", "tool_e", "tool_f")) {
            tools.add(new SelectableTool(name, "desc", List.of(), false));
        }
        tools.add(new SelectableTool("knowledge_search", "检索知识库", List.of(), true));
        AgentToolRegistry toolRegistry = new AgentToolRegistry(new ArrayList<>(tools));
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(),
                "tool_a", "tool_b", "tool_c", "tool_d", "tool_e", "tool_f", "knowledge_search");
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "forbidden_tool", "{}"))
                .thenReturn(completion("抱歉", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "调用 forbidden_tool"));

        assertThat(result.steps()).anySatisfy(step -> {
            assertThat(step.name()).isEqualTo("forbidden_tool");
            assertThat(step.status()).isEqualTo("failed");
        });
        assertThat(tools.get(0).callCount.get()).isZero();
        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort, times(2)).chat(captor.capture());
        assertThat(captor.getAllValues().get(0).tools()).extracting(ToolDefinition::name)
                .doesNotContain("forbidden_tool")
                .hasSize(6);
    }

    // ── P1 重复工具调用停滞检测 ────────────────────────────────

    @Test
    void stagnationStopsAfterMaxRepeatsAndDoesNotExecuteBlockedCall() {
        RecordingTool tool = new RecordingTool("loop", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(),
                new StagnationProperties(), "loop");
        when(chatPort.chat(any())).thenReturn(toolCallCompletion("c", "loop", "{\"secret\":\"参数原文\"}"));

        AgentRunner.RunResult result = runner.run(
                new AgentRunner.RunRequest("conv-1", "用户输入秘密"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.STAGNATED);
        assertThat(result.answer()).contains("检测到重复调用同一工具且无新进展");
        assertThat(tool.callCount.get()).isEqualTo(2);
        assertThat(result.steps().stream().filter(step -> "tool".equals(step.kind())).count()).isEqualTo(2);
        assertThat(stepNames()).contains("stagnation");
        String stagnationSummary = org.mockito.Mockito.mockingDetails(traceRecorder).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("step"))
                .filter(inv -> "stagnation".equals(inv.getArgument(4)))
                .map(inv -> java.util.Objects.toString(inv.getArgument(7), ""))
                .findFirst().orElse("");
        assertThat(stagnationSummary).contains("tool=loop").contains("repeats=2")
                .doesNotContain("参数原文").doesNotContain("用户输入秘密");
    }

    @Test
    void canonicalArgumentsWithDifferentKeyOrderShareSignature() {
        RecordingTool tool = new RecordingTool("loop", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(),
                new StagnationProperties(), "loop");
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "loop", "{\"a\":1,\"b\":2}"))
                .thenReturn(toolCallCompletion("c2", "loop", "{\"b\": 2, \"a\": 1}"))
                .thenReturn(toolCallCompletion("c3", "loop", "{\"a\":1,\"b\":2}"));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "循环"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.STAGNATED);
        assertThat(tool.callCount.get()).isEqualTo(2);
    }

    @Test
    void differentArgumentsAreNotTreatedAsStagnation() {
        RecordingTool tool = new RecordingTool("loop", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(),
                new StagnationProperties(), "loop");
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "loop", "{\"q\":\"a\"}"))
                .thenReturn(toolCallCompletion("c2", "loop", "{\"q\":\"b\"}"))
                .thenReturn(completion("完成", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "两个不同参数"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.STOP);
        assertThat(tool.callCount.get()).isEqualTo(2);
        assertThat(stepNames()).doesNotContain("stagnation");
    }

    @Test
    void disabledStagnationFallsBackToBudgetExhausted() {
        RecordingTool tool = new RecordingTool("loop", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        StagnationProperties disabled = new StagnationProperties();
        disabled.setEnabled(false);
        disabled.setMaxRepeats(2);
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(), disabled, "loop");
        when(chatPort.chat(any())).thenReturn(toolCallCompletion("c", "loop", "{}"));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "循环"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.BUDGET_EXHAUSTED);
        assertThat(tool.callCount.get()).isEqualTo(5);
        assertThat(stepNames()).doesNotContain("stagnation");
    }

    // ── P1 11.2b 工具结果边界与重试分类 ─────────────────────────

    @Test
    void oversizedToolResultIsTruncatedBeforeHistoryAndTraceRecordsCounts() {
        RecordingTool tool = new RecordingTool("big", "x".repeat(5000));
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        ToolResultLimitProperties limitProperties = new ToolResultLimitProperties();
        limitProperties.setMaxModelChars(100);
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(),
                new StagnationProperties(), limitProperties, "big");
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "big", "{}"))
                .thenReturn(completion("完成", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "查大结果"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.STOP);
        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort, org.mockito.Mockito.times(2)).chat(captor.capture());
        String toolText = captor.getAllValues().get(1).messages().stream()
                .filter(m -> m instanceof AgentMessage.ToolResult)
                .map(m -> ((AgentMessage.ToolResult) m).text())
                .findFirst().orElseThrow();
        assertThat(toolText).startsWith("<untrusted_content tool=\"big\">" + "x".repeat(100));
        assertThat(toolText).contains("工具结果已截断：原长 5000 字符，仅保留前 100 字符");
        assertThat(toolText).endsWith("</untrusted_content>");
        assertThat(toolText).doesNotContain("x".repeat(101));

        List<String> summaries = org.mockito.Mockito.mockingDetails(traceRecorder).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("step"))
                .filter(inv -> "tool-result-limit".equals(inv.getArgument(4)))
                .map(inv -> java.util.Objects.toString(inv.getArgument(7), ""))
                .toList();
        assertThat(summaries).containsExactly("tool=big;originalChars=5000;keptChars=100");
    }

    @Test
    void failedToolResultsCarryRetryClassificationForModel() {
        AgentTool boom = new AgentTool() {
            @Override
            public String name() {
                return "boom";
            }

            @Override
            public String description() {
                return "抛异常";
            }

            @Override
            public String inputSchema() {
                return "{}";
            }

            @Override
            public com.jobpilot.ai.ApprovalMode approvalMode() {
                return com.jobpilot.ai.ApprovalMode.AUTO;
            }

            @Override
            public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
                throw new IllegalStateException("数据库炸了");
            }
        };
        AgentTool invalid = new AgentTool() {
            @Override
            public String name() {
                return "invalid";
            }

            @Override
            public String description() {
                return "参数校验失败";
            }

            @Override
            public String inputSchema() {
                return "{}";
            }

            @Override
            public com.jobpilot.ai.ApprovalMode approvalMode() {
                return com.jobpilot.ai.ApprovalMode.AUTO;
            }

            @Override
            public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
                return ToolExecutionResult.failed(context.callId(), "invalid",
                        "缺少必填参数", ToolErrorCode.INVALID_ARGUMENTS);
            }
        };
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(boom, invalid));
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(),
                new StagnationProperties(), new ToolResultLimitProperties(), "boom", "invalid");
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "boom", "{\"q\":1}"))
                .thenReturn(toolCallCompletion("c2", "invalid", "{\"q\":2}"))
                .thenReturn(completion("我来说明失败原因", List.of()));

        AgentRunner.RunResult result = runner.run(new AgentRunner.RunRequest("conv-1", "触发两种失败"));

        assertThat(result.finishReason()).isEqualTo(FinishReason.STOP);
        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort, org.mockito.Mockito.times(3)).chat(captor.capture());
        List<String> toolTexts = captor.getAllValues().get(2).messages().stream()
                .filter(m -> m instanceof AgentMessage.ToolResult)
                .map(m -> ((AgentMessage.ToolResult) m).text())
                .toList();
        assertThat(toolTexts).hasSize(2);
        assertThat(toolTexts.get(0)).contains("[错误分类：可重试（RETRYABLE）]")
                .endsWith("[错误分类：可重试（RETRYABLE）]</untrusted_content>");
        assertThat(toolTexts.get(1)).contains("[错误分类：不可重试（NON_RETRYABLE）]")
                .endsWith("[错误分类：不可重试（NON_RETRYABLE）]</untrusted_content>");
    }

    @Test
    void oversizedFailedResultIsTruncatedAndStillCarriesClassification() {
        AgentTool invalid = new AgentTool() {
            @Override
            public String name() {
                return "invalid";
            }

            @Override
            public String description() {
                return "返回超长失败信息";
            }

            @Override
            public String inputSchema() {
                return "{}";
            }

            @Override
            public com.jobpilot.ai.ApprovalMode approvalMode() {
                return com.jobpilot.ai.ApprovalMode.AUTO;
            }

            @Override
            public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
                return ToolExecutionResult.failed(context.callId(), "invalid",
                        "e".repeat(500), ToolErrorCode.INVALID_ARGUMENTS);
            }
        };
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(invalid));
        ToolResultLimitProperties limitProperties = new ToolResultLimitProperties();
        limitProperties.setMaxModelChars(50);
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(),
                new StagnationProperties(), limitProperties, "invalid");
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "invalid", "{}"))
                .thenReturn(completion("完成", List.of()));

        runner.run(new AgentRunner.RunRequest("conv-1", "超长失败"));

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort, org.mockito.Mockito.times(2)).chat(captor.capture());
        String toolText = captor.getAllValues().get(1).messages().stream()
                .filter(m -> m instanceof AgentMessage.ToolResult)
                .map(m -> ((AgentMessage.ToolResult) m).text())
                .findFirst().orElseThrow();
        assertThat(toolText).contains("工具结果已截断：原长 500 字符，仅保留前 50 字符");
        assertThat(toolText).endsWith("\n[错误分类：不可重试（NON_RETRYABLE）]</untrusted_content>");
        assertThat(toolText).doesNotContain("e".repeat(51));
    }

    @Test
    void successfulToolResultHasNoRetryClassification() {
        RecordingTool tool = new RecordingTool("oktool", "ok");
        AgentToolRegistry toolRegistry = new AgentToolRegistry(List.of(tool));
        runner = newSelectionRunner(toolRegistry, new ToolSelectionProperties(), "oktool");
        when(chatPort.chat(any()))
                .thenReturn(toolCallCompletion("c1", "oktool", "{}"))
                .thenReturn(completion("完成", List.of()));

        runner.run(new AgentRunner.RunRequest("conv-1", "成功调用"));

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort, org.mockito.Mockito.times(2)).chat(captor.capture());
        String toolText = captor.getAllValues().get(1).messages().stream()
                .filter(m -> m instanceof AgentMessage.ToolResult)
                .map(m -> ((AgentMessage.ToolResult) m).text())
                .findFirst().orElseThrow();
        assertThat(toolText).isEqualTo("<untrusted_content tool=\"oktool\">ok</untrusted_content>");
        assertThat(toolText).doesNotContain("错误分类");
    }

    private AgentRunner newSelectionRunner(AgentToolRegistry toolRegistry,
                                            ToolSelectionProperties selectionProperties,
                                            String... allowedTools) {
        return newSelectionRunner(toolRegistry, selectionProperties, new StagnationProperties(), allowedTools);
    }

    private AgentRunner newSelectionRunner(AgentToolRegistry toolRegistry,
                                            ToolSelectionProperties selectionProperties,
                                            StagnationProperties stagnationProperties,
                                            String... allowedTools) {
        return newSelectionRunner(toolRegistry, selectionProperties, stagnationProperties,
                new ToolResultLimitProperties(), allowedTools);
    }

    private AgentRunner newSelectionRunner(AgentToolRegistry toolRegistry,
                                            ToolSelectionProperties selectionProperties,
                                            StagnationProperties stagnationProperties,
                                            ToolResultLimitProperties toolResultLimitProperties,
                                            String... allowedTools) {
        AgentProperties props = new AgentProperties(5, 8, Duration.ofSeconds(2), 1,
                null, 0.2, 1024, "local");
        var definition = new com.jobpilot.agent.definition.AgentDefinition(
                "job_copilot", "测试助手", "测试定义", "测试 system prompt",
                java.util.Set.of(allowedTools), false, null, null);
        AgentRegistry agentRegistry = new AgentRegistry(List.of(definition), toolRegistry);
        return new AgentRunner(chatPort, toolRegistry, traceRecorder, usageRecorder, props, agentRegistry,
                new ContextAssembler(), new ContextProperties(6000, 24, true, 16, 8, 6, 5),
                new OutputGuardrail(new GuardrailProperties(8000, 20, true, true, true)),
                selectionProperties, stagnationProperties, toolResultLimitProperties);
    }

    private static final class SelectableTool implements AgentTool {
        private final String name;
        private final String description;
        private final List<String> keywords;
        private final boolean alwaysInclude;
        private final AtomicInteger callCount = new AtomicInteger();

        private SelectableTool(String name, String description, List<String> keywords, boolean alwaysInclude) {
            this.name = name;
            this.description = description;
            this.keywords = keywords;
            this.alwaysInclude = alwaysInclude;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public List<String> keywords() {
            return keywords;
        }

        @Override
        public boolean alwaysInclude() {
            return alwaysInclude;
        }

        @Override
        public String inputSchema() {
            return "{}";
        }

        @Override
        public com.jobpilot.ai.ApprovalMode approvalMode() {
            return com.jobpilot.ai.ApprovalMode.AUTO;
        }

        @Override
        public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
            callCount.incrementAndGet();
            return ToolExecutionResult.success(context.callId(), name, "ok", null);
        }
    }

    private static final class RecordingSink implements AgentRunSink {
        private final boolean streaming;
        private final List<String> deltas;
        private final List<String> kinds;
        private final List<String> dones;

        private RecordingSink(boolean streaming, List<String> deltas, List<String> kinds, List<String> dones) {
            this.streaming = streaming;
            this.deltas = deltas;
            this.kinds = kinds;
            this.dones = dones;
        }

        @Override
        public boolean isStreaming() {
            return streaming;
        }

        @Override
        public void onStart(String traceId, String conversationId, String agentId) {
        }

        @Override
        public void onDelta(String text) {
            deltas.add(text);
        }

        @Override
        public void onStep(AgentRunner.Step step) {
            kinds.add(step.kind());
        }

        @Override
        public void onDone(AgentRunner.RunResult result) {
            dones.add(result.answer());
        }

        @Override
        public void onError(String code, String message) {
        }
    }

    private List<String> stepNames() {
        return org.mockito.Mockito.mockingDetails(traceRecorder).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("step"))
                .map(inv -> java.util.Objects.toString(inv.getArgument(4), ""))
                .toList();
    }

    private static final class SequencedCitedTool implements AgentTool {
        private final AtomicInteger callCount = new AtomicInteger();

        @Override
        public String name() {
            return "knowledge_search";
        }

        @Override
        public String description() {
            return "带引用的检索工具";
        }

        @Override
        public String inputSchema() {
            return "{}";
        }

        @Override
        public com.jobpilot.ai.ApprovalMode approvalMode() {
            return com.jobpilot.ai.ApprovalMode.AUTO;
        }

        @Override
        public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
            int n = callCount.incrementAndGet();
            if (n == 1) {
                return ToolExecutionResult.success(context.callId(), name(),
                        "[1] 证据A\n[2] 证据B\n[3] 证据C\n正文 [9] 保留", null,
                        List.of(citation("a"), citation("b"), citation("c")));
            }
            return ToolExecutionResult.success(context.callId(), name(),
                    "[1] 证据D\n[2] 证据E\n正文 [9] 保留", null,
                    List.of(citation("d"), citation("e")));
        }

        private static Citation citation(String id) {
            return new Citation(id, "doc-" + id, "章节", "chunk-" + id, 0, 1);
        }
    }

    // ── helpers ────────────────────────────────────────────────

    private AgentRegistry registryWithDefinition(String id, AgentToolRegistry toolRegistry) {
        return new AgentRegistry(List.of(new com.jobpilot.agent.definition.AgentDefinition(
                id, "测试", "d", "prompt", java.util.Set.of(), false, null, null)), toolRegistry);
    }

    private ChatCompletion completion(String content, List<ToolCall> toolCalls) {
        return new ChatCompletion(content, toolCalls, FinishReason.STOP, null, "test", "test-model");
    }

    private ChatCompletion toolCallCompletion(String callId, String toolName, String arguments) {
        return new ChatCompletion("", List.of(new ToolCall(callId, toolName, arguments)),
                FinishReason.TOOL_CALLS, null, "test", "test-model");
    }

    private static final class RecordingTool implements AgentTool {
        private final String name;
        private final String reply;
        private final AtomicInteger callCount = new AtomicInteger();
        private ToolExecutionContext lastContext;

        private RecordingTool(String name, String reply) {
            this.name = name;
            this.reply = reply;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String description() {
            return "测试工具";
        }

        @Override
        public String inputSchema() {
            return "{}";
        }

        @Override
        public com.jobpilot.ai.ApprovalMode approvalMode() {
            return com.jobpilot.ai.ApprovalMode.AUTO;
        }

        @Override
        public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
            callCount.incrementAndGet();
            lastContext = context;
            return ToolExecutionResult.success(context.callId(), name, reply, null);
        }
    }
}
