package com.jobpilot.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobpilot.agent.AgentRunner;
import com.jobpilot.agent.AgentTool;
import com.jobpilot.agent.definition.AgentDefinition;
import com.jobpilot.agent.definition.AgentRegistry;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.ai.ToolErrorCode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.common.RequestId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 子 Agent 委托工具（P1 11.5b）：把独立子任务同步交给内置专家 Agent，上下文隔离。
 *
 * <h3>边界</h3>
 * <ul>
 *   <li><b>租户</b>：只来自认证上下文（{@link ToolExecutionContext} 由 runner 注入），参数里的
 *       {@code userId} 被忽略；子运行同线程继承 {@code UserContext}，不换取租户。</li>
 *   <li><b>隔离</b>：子运行只接收自包含 {@code task}（{@code priorMessages} 与
 *       {@code ContextInputs} 均为空），不继承父对话历史；父流式 sink 不接收子 Agent 增量。</li>
 *   <li><b>递归</b>：目标 Agent 白名单包含本工具时直接拒绝，当前等价于禁止委托给
 *       {@code job_copilot} 自身，递归深度固定为 1。</li>
 *   <li><b>HITL</b>：子运行返回 {@code draftIds} 时转成 {@code PENDING_APPROVAL} 并透传
 *       {@code data.draftId}，父 runner 按既有短路流程结束，不自动审批。</li>
 *   <li><b>异常</b>：所有失败转成 FAILED 结果，绝不向调用方外抛。</li>
 * </ul>
 */
@Component
public class DelegateToAgentTool implements AgentTool {

    public static final String NAME = "delegate_to_agent";

    private static final Logger log = LoggerFactory.getLogger(DelegateToAgentTool.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String INPUT_SCHEMA = """
            {
              "type": "object",
              "properties": {
                "agentId": {"type": "string", "description": "目标子 Agent id，如 memory_curator 或 interviewer"},
                "task":    {"type": "string", "description": "自包含的任务说明；子 Agent 不继承当前对话历史，请写清必要背景与期望输出"}
              },
              "required": ["agentId", "task"]
            }""";

    private final DelegationProperties props;
    private final ObjectProvider<AgentRunner> runnerProvider;
    private final ObjectProvider<AgentRegistry> registryProvider;

    @Autowired
    public DelegateToAgentTool(DelegationProperties props,
                               ObjectProvider<AgentRunner> runnerProvider,
                               ObjectProvider<AgentRegistry> registryProvider) {
        this.props = props == null ? new DelegationProperties() : props;
        this.runnerProvider = runnerProvider;
        this.registryProvider = registryProvider;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "把独立子任务委托给内置专家子 Agent（memory_curator 整理候选记忆、interviewer 生成一道面试题）。"
                + "子 Agent 只收到 task 文本，不继承当前对话历史；返回结果供你综合回复。";
    }

    @Override
    public List<String> keywords() {
        return List.of("委托", "子智能体", "子 Agent", "交给", "转交", "记忆整理", "模拟面试", "面试题", "delegate");
    }

    @Override
    public String inputSchema() {
        return INPUT_SCHEMA;
    }

    @Override
    public ApprovalMode approvalMode() {
        return ApprovalMode.AUTO;
    }

    @Override
    public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
        JsonNode args;
        try {
            args = MAPPER.readTree(argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson);
        } catch (Exception e) {
            return failed(context, "参数不是合法 JSON。", ToolErrorCode.INVALID_ARGUMENTS);
        }
        if (args == null || !args.isObject()) {
            return failed(context, "参数必须是 JSON 对象。", ToolErrorCode.INVALID_ARGUMENTS);
        }
        AgentToolSupport.warnForgedUserId(args, NAME, context);
        if (!props.isEnabled()) {
            return failed(context, "子 Agent 委托能力当前已禁用。", ToolErrorCode.INVALID_ARGUMENTS);
        }
        String agentId = args.path("agentId").asText("").strip();
        String task = args.path("task").asText("").strip();
        if (agentId.isEmpty()) {
            return failed(context, "缺少必填参数 agentId。", ToolErrorCode.INVALID_ARGUMENTS);
        }
        if (task.isEmpty()) {
            return failed(context, "缺少必填参数 task。", ToolErrorCode.INVALID_ARGUMENTS);
        }
        int taskChars = task.codePointCount(0, task.length());
        if (taskChars > props.getMaxTaskChars()) {
            return failed(context, "task 超过长度上限 " + props.getMaxTaskChars() + " 字符。",
                    ToolErrorCode.INVALID_ARGUMENTS);
        }
        AgentRegistry agentRegistry;
        try {
            agentRegistry = registryProvider.getObject();
        } catch (RuntimeException e) {
            log.warn("子 Agent 委托无法获取注册表 traceId={}", context.traceId(), e);
            return failed(context, "子 Agent 执行失败：" + safeMessage(e), ToolErrorCode.TOOL_FAILED);
        }
        AgentDefinition target = agentRegistry.find(agentId).orElse(null);
        if (target == null) {
            return failed(context, "未知子 Agent：" + agentId + "。", ToolErrorCode.NOT_FOUND);
        }
        if (target.allowedTools().contains(NAME)) {
            return failed(context, "目标 Agent " + agentId + " 允许继续委托，禁止递归或自委托。",
                    ToolErrorCode.INVALID_ARGUMENTS);
        }

        AgentRunner runner;
        try {
            runner = runnerProvider.getObject();
        } catch (RuntimeException e) {
            log.warn("子 Agent 委托无法获取 runner traceId={} target={}", context.traceId(), target.id(), e);
            return failed(context, "子 Agent 执行失败：" + safeMessage(e), ToolErrorCode.TOOL_FAILED);
        }

        String parentRequestId = MDC.get(RequestId.MDC_KEY);
        AgentRunner.RunResult nested;
        // 嵌套 run 在同线程同步执行：临时移除父 requestId，避免子运行复用父 traceId
        MDC.remove(RequestId.MDC_KEY);
        try {
            nested = runner.run(new AgentRunner.RunRequest(target.id(), context.conversationId(), task));
        } catch (RuntimeException e) {
            log.warn("子 Agent 委托执行异常 traceId={} target={}", context.traceId(), target.id(), e);
            return failed(context, "子 Agent 执行失败：" + safeMessage(e), ToolErrorCode.TOOL_FAILED);
        } finally {
            if (parentRequestId == null) {
                MDC.remove(RequestId.MDC_KEY);
            } else {
                MDC.put(RequestId.MDC_KEY, parentRequestId);
            }
        }
        if (nested == null) {
            return failed(context, "子 Agent 未返回结果。", ToolErrorCode.TOOL_FAILED);
        }
        String answer = nested.answer() == null ? "" : nested.answer();
        FinishReason reason = nested.finishReason() == null ? FinishReason.ERROR : nested.finishReason();
        if (reason == FinishReason.ERROR) {
            return failed(context, "子 Agent 执行失败：" + (answer.isEmpty() ? "模型调用失败" : answer),
                    ToolErrorCode.TOOL_FAILED);
        }
        List<String> draftIds = nested.draftIds() == null ? List.of() : nested.draftIds();
        if (!draftIds.isEmpty()) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("draftId", draftIds.get(0));
            data.put("draftIds", List.copyOf(draftIds));
            data.put("delegatedAgentId", target.id());
            StringBuilder summary = new StringBuilder("子 Agent ").append(target.id())
                    .append(" 已生成待审批草稿（").append(draftIds.size()).append(" 个），请前往审批中心确认。");
            if (!answer.isEmpty()) {
                summary.append("\n").append(answer);
            }
            return ToolExecutionResult.pendingApproval(context.callId(), NAME, summary.toString(), data);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("agentId", target.id());
        data.put("finishReason", reason.name());
        String text = "[子 Agent " + target.id() + " 完成]\n"
                + (answer.isEmpty() ? "（子 Agent 未返回文本内容）" : answer);
        return ToolExecutionResult.success(context.callId(), NAME, text, data);
    }

    private ToolExecutionResult failed(ToolExecutionContext context, String message, String errorCode) {
        return ToolExecutionResult.failed(context.callId(), NAME, message, errorCode);
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
