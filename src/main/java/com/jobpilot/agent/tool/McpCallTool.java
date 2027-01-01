package com.jobpilot.agent.tool;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobpilot.agent.AgentTool;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.McpToolCallResult;
import com.jobpilot.ai.McpToolInfo;
import com.jobpilot.ai.McpToolPort;
import com.jobpilot.ai.ToolErrorCode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 外部 MCP 只读工具调用入口（P1 11.6）。
 *
 * <h3>边界</h3>
 * <ul>
 *   <li><b>只读</b>：仅允许远端声明 {@code readOnlyHint=true} 的工具；列出时过滤，调用前校验。
 *       本切片不接 HITL 审批链，因此任何可能写入外部状态的工具一律拒绝。</li>
 *   <li><b>服务选择</b>：只能选管理员在配置中声明的服务名，模型不能传 URL；未知/禁用服务返回
 *       {@code NOT_FOUND}，未启用/参数非法返回 {@code INVALID_ARGUMENTS}。</li>
 *   <li><b>异常</b>：端口异常与远端 {@code isError=true} 均转成 {@code FAILED + TOOL_FAILED}
 *       （可重试），绝不向 runner 外抛。</li>
 *   <li><b>租户</b>：只来自认证上下文；参数里的 {@code userId} 被忽略（MCP 服务是全局配置，
 *       不是按用户直连）。</li>
 * </ul>
 */
@Component
public class McpCallTool implements AgentTool {

    public static final String NAME = "mcp_call";

    private static final Logger log = LoggerFactory.getLogger(McpCallTool.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_LISTED_TOOLS = 50;

    private static final String INPUT_SCHEMA = """
            {
              "type": "object",
              "properties": {
                "server": {"type": "string", "description": "已配置的 MCP 服务名"},
                "tool":   {"type": "string", "description": "要调用的只读工具名；省略则列出该服务的只读工具"},
                "arguments": {
                  "type": "object",
                  "description": "传给工具的 JSON 参数对象（也接受 JSON 对象字符串）；省略为 {}"
                }
              },
              "required": ["server"]
            }""";

    private final McpToolPort port;

    public McpCallTool(McpToolPort port) {
        this.port = port;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "访问已配置的外部 MCP 服务中的只读工具：只传 server 时列出该服务的只读工具；"
                + "同时传 tool（及可选 arguments）时调用并返回文本结果。写操作类 MCP 工具一律不可调用。";
    }

    @Override
    public List<String> keywords() {
        return List.of("mcp", "外部工具", "外部服务", "只读工具", "工具列表", "插件");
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
        try {
            return doExecute(context, argumentsJson);
        } catch (RuntimeException e) {
            log.warn("MCP 工具执行异常 traceId={}: {}", context.traceId(), e.getClass().getSimpleName());
            return failed(context, "MCP 服务调用失败：" + safeMessage(e), ToolErrorCode.TOOL_FAILED);
        }
    }

    private ToolExecutionResult doExecute(ToolExecutionContext context, String argumentsJson) {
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
        if (port == null || !port.enabled()) {
            return failed(context, "MCP 工具能力当前已禁用。", ToolErrorCode.INVALID_ARGUMENTS);
        }
        String server = args.path("server").asText("").strip();
        if (server.isEmpty()) {
            return failed(context, "缺少必填参数 server。", ToolErrorCode.INVALID_ARGUMENTS);
        }
        if (!port.serverNames().contains(server)) {
            return failed(context, "未知或未启用的 MCP 服务：" + server + "。", ToolErrorCode.NOT_FOUND);
        }
        String tool = args.path("tool").asText("").strip();
        Map<String, Object> callArguments;
        try {
            callArguments = parseArguments(args.get("arguments"));
        } catch (IllegalArgumentException e) {
            return failed(context, e.getMessage(), ToolErrorCode.INVALID_ARGUMENTS);
        }
        if (tool.isEmpty()) {
            return listTools(context, server);
        }
        return callTool(context, server, tool, callArguments);
    }

    private ToolExecutionResult listTools(ToolExecutionContext context, String server) {
        List<McpToolInfo> all = port.listTools(server);
        List<McpToolInfo> readOnly = new ArrayList<>();
        if (all != null) {
            for (McpToolInfo info : all) {
                if (info != null && info.readOnly() && !info.name().isBlank()) {
                    readOnly.add(info);
                }
            }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("server", server);
        data.put("tool", "");
        data.put("mode", "list");
        if (readOnly.isEmpty()) {
            return ToolExecutionResult.success(context.callId(), NAME,
                    "MCP 服务 " + server + " 当前没有可用的只读工具。", data);
        }
        StringBuilder text = new StringBuilder("MCP 服务 ").append(server).append(" 的只读工具：\n");
        int limit = Math.min(readOnly.size(), MAX_LISTED_TOOLS);
        for (int i = 0; i < limit; i++) {
            McpToolInfo info = readOnly.get(i);
            text.append("- ").append(info.name());
            String description = info.description().strip();
            if (!description.isEmpty()) {
                text.append("：").append(description);
            }
            text.append('\n');
        }
        if (readOnly.size() > limit) {
            text.append("（仅列出前 ").append(limit).append(" 个，共 ").append(readOnly.size()).append(" 个只读工具）");
        }
        return ToolExecutionResult.success(context.callId(), NAME, text.toString().stripTrailing(), data);
    }

    private ToolExecutionResult callTool(ToolExecutionContext context, String server, String tool,
                                         Map<String, Object> callArguments) {
        List<McpToolInfo> tools = port.listTools(server);
        McpToolInfo target = null;
        if (tools != null) {
            for (McpToolInfo info : tools) {
                if (info != null && tool.equals(info.name())) {
                    target = info;
                    break;
                }
            }
        }
        if (target == null) {
            return failed(context, "MCP 服务 " + server + " 中不存在工具 " + tool + "。",
                    ToolErrorCode.INVALID_ARGUMENTS);
        }
        if (!target.readOnly()) {
            return failed(context, "MCP 工具 " + server + "/" + tool + " 不是只读工具，已拒绝调用。",
                    ToolErrorCode.INVALID_ARGUMENTS);
        }
        McpToolCallResult result = port.callTool(server, tool, callArguments);
        if (result == null) {
            return failed(context, "MCP 服务未返回结果。", ToolErrorCode.TOOL_FAILED);
        }
        if (result.error()) {
            String detail = result.text().isBlank() ? "未知错误" : result.text();
            return failed(context, "MCP 工具返回错误：" + detail, ToolErrorCode.TOOL_FAILED);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("server", server);
        data.put("tool", tool);
        data.put("mode", "call");
        String body = result.text().isBlank() ? "（工具未返回文本内容）" : result.text();
        return ToolExecutionResult.success(context.callId(), NAME,
                "[MCP " + server + "/" + tool + " 结果]\n" + body, data);
    }

    private Map<String, Object> parseArguments(JsonNode argumentsNode) {
        if (argumentsNode == null || argumentsNode.isNull() || argumentsNode.isMissingNode()) {
            return Map.of();
        }
        JsonNode objectNode = argumentsNode;
        if (argumentsNode.isTextual()) {
            String raw = argumentsNode.asText();
            if (raw.isBlank()) {
                throw new IllegalArgumentException("arguments 必须是 JSON 对象，不能为空字符串。");
            }
            try {
                objectNode = MAPPER.readTree(raw);
            } catch (Exception e) {
                throw new IllegalArgumentException("arguments 不是合法 JSON 对象字符串。");
            }
        }
        if (objectNode == null || !objectNode.isObject()) {
            throw new IllegalArgumentException("arguments 必须是 JSON 对象。");
        }
        return MAPPER.convertValue(objectNode, new TypeReference<LinkedHashMap<String, Object>>() { });
    }

    private ToolExecutionResult failed(ToolExecutionContext context, String message, String errorCode) {
        return ToolExecutionResult.failed(context.callId(), NAME, message, errorCode);
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
