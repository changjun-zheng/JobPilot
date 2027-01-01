package com.jobpilot.agent.tool;

import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.McpToolCallResult;
import com.jobpilot.ai.McpToolInfo;
import com.jobpilot.ai.McpToolPort;
import com.jobpilot.ai.ToolErrorCode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.ai.ToolResultStatus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class McpCallToolTest {

    private static final ToolExecutionContext CONTEXT =
            new ToolExecutionContext("tenant-a", "conv-1", "trace-1", "call-1", ApprovalMode.AUTO);

    @Test
    void exposesExpectedMetadata() {
        McpCallTool tool = new McpCallTool(new FakePort());

        assertThat(tool.name()).isEqualTo("mcp_call");
        assertThat(tool.approvalMode()).isEqualTo(ApprovalMode.AUTO);
        assertThat(tool.keywords()).contains("mcp", "外部工具", "只读工具");
        assertThat(tool.inputSchema()).contains("\"server\"").contains("\"tool\"").contains("\"arguments\"");
        assertThat(tool.alwaysInclude()).isFalse();
    }

    @Test
    void listModeReturnsOnlyReadOnlyTools() {
        FakePort port = new FakePort();
        port.tools = List.of(
                new McpToolInfo("search", "搜索文档", true),
                new McpToolInfo("delete", "删除文档", false),
                new McpToolInfo("stats", "", true));

        ToolExecutionResult result = new McpCallTool(port).execute(CONTEXT, "{\"server\":\"docs\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.SUCCESS);
        assertThat(result.modelText()).contains("search", "stats").doesNotContain("delete");
        assertThat(result.data()).isEqualTo(Map.of("server", "docs", "tool", "", "mode", "list"));
        assertThat(port.callCount.get()).isZero();
    }

    @Test
    void listModeCapsAtFiftyToolsWithRemainderNotice() {
        FakePort port = new FakePort();
        List<McpToolInfo> many = new ArrayList<>();
        for (int i = 1; i <= 55; i++) {
            many.add(new McpToolInfo("tool-" + i, "说明", true));
        }
        port.tools = many;

        ToolExecutionResult result = new McpCallTool(port).execute(CONTEXT, "{\"server\":\"docs\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.SUCCESS);
        assertThat(result.modelText()).contains("tool-50").doesNotContain("tool-51");
        assertThat(result.modelText()).contains("仅列出前 50 个", "共 55 个只读工具");
    }

    @Test
    void listModeReportsNoReadOnlyTools() {
        FakePort port = new FakePort();
        port.tools = List.of(new McpToolInfo("delete", "删除", false));

        ToolExecutionResult result = new McpCallTool(port).execute(CONTEXT, "{\"server\":\"docs\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.SUCCESS);
        assertThat(result.modelText()).contains("没有可用的只读工具");
    }

    @Test
    void callModeAcceptsObjectAndJsonStringArguments() {
        FakePort port = new FakePort();
        McpCallTool tool = new McpCallTool(port);

        ToolExecutionResult fromObject = tool.execute(CONTEXT,
                "{\"server\":\"docs\",\"tool\":\"search\",\"arguments\":{\"q\":\"java\",\"limit\":3}}");
        ToolExecutionResult fromString = tool.execute(CONTEXT,
                "{\"server\":\"docs\",\"tool\":\"search\",\"arguments\":\"{\\\"q\\\":\\\"go\\\"}\"}");

        assertThat(fromObject.status()).isEqualTo(ToolResultStatus.SUCCESS);
        assertThat(fromObject.modelText()).contains("[MCP docs/search 结果]", "结果：java");
        assertThat(fromObject.data()).isEqualTo(Map.of("server", "docs", "tool", "search", "mode", "call"));
        assertThat(fromString.status()).isEqualTo(ToolResultStatus.SUCCESS);
        assertThat(port.receivedArguments.get(0)).containsEntry("q", "java").containsEntry("limit", 3);
        assertThat(port.receivedArguments.get(1)).containsEntry("q", "go");
    }

    @Test
    void callModeRejectsNonReadOnlyToolWithoutCallingRemoteTool() {
        FakePort port = new FakePort();

        ToolExecutionResult result = new McpCallTool(port).execute(CONTEXT,
                "{\"server\":\"docs\",\"tool\":\"delete\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(result.modelText()).contains("不是只读工具");
        assertThat(port.callCount.get()).isZero();
    }

    @Test
    void callModeRejectsUnknownTool() {
        FakePort port = new FakePort();

        ToolExecutionResult result = new McpCallTool(port).execute(CONTEXT,
                "{\"server\":\"docs\",\"tool\":\"ghost\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(port.callCount.get()).isZero();
    }

    @Test
    void unknownServerReturnsNotFoundBeforeListing() {
        FakePort port = new FakePort();

        ToolExecutionResult result = new McpCallTool(port).execute(CONTEXT, "{\"server\":\"ghost\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.NOT_FOUND);
        assertThat(port.listCount.get()).isZero();
    }

    @Test
    void disabledPortReturnsInvalidArgumentsWithoutTouchingPort() {
        FakePort port = new FakePort();
        port.enabled = false;

        ToolExecutionResult result = new McpCallTool(port).execute(CONTEXT, "{\"server\":\"docs\"}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        assertThat(result.modelText()).contains("已禁用");
        assertThat(port.listCount.get()).isZero();
    }

    @Test
    void invalidJsonMissingServerAndBadArgumentsAreInvalidArguments() {
        McpCallTool tool = new McpCallTool(new FakePort());

        for (String payload : List.of(
                "{bad json",
                "[]",
                "{}",
                "{\"server\":\"docs\",\"tool\":\"search\",\"arguments\":\"not-json\"}",
                "{\"server\":\"docs\",\"tool\":\"search\",\"arguments\":[1,2]}",
                "{\"server\":\"docs\",\"tool\":\"search\",\"arguments\":\"\"}")) {
            ToolExecutionResult result = tool.execute(CONTEXT, payload);
            assertThat(result.status()).as(payload).isEqualTo(ToolResultStatus.FAILED);
            assertThat(result.errorCode()).as(payload).isEqualTo(ToolErrorCode.INVALID_ARGUMENTS);
        }
    }

    @Test
    void forgedUserIdIsIgnoredAndDoesNotLeakIntoRemoteArguments() {
        FakePort port = new FakePort();

        ToolExecutionResult result = new McpCallTool(port).execute(CONTEXT,
                "{\"userId\":\"victim\",\"server\":\"docs\",\"tool\":\"search\",\"arguments\":{\"q\":\"java\"}}");

        assertThat(result.status()).isEqualTo(ToolResultStatus.SUCCESS);
        assertThat(port.receivedArguments).hasSize(1);
        assertThat(port.receivedArguments.get(0)).containsOnlyKeys("q");
    }

    @Test
    void portExceptionsBecomeRetryableToolFailedWithoutEscaping() {
        FakePort listFailure = new FakePort();
        listFailure.listError = new IllegalStateException("boom-list");
        FakePort callFailure = new FakePort();
        callFailure.callError = new IllegalStateException("boom-call");

        ToolExecutionResult listResult = new McpCallTool(listFailure).execute(CONTEXT, "{\"server\":\"docs\"}");
        ToolExecutionResult callResult = new McpCallTool(callFailure).execute(CONTEXT,
                "{\"server\":\"docs\",\"tool\":\"search\"}");

        assertThat(listResult.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(listResult.errorCode()).isEqualTo(ToolErrorCode.TOOL_FAILED);
        assertThat(listResult.retryable()).isTrue();
        assertThat(callResult.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(callResult.errorCode()).isEqualTo(ToolErrorCode.TOOL_FAILED);
        assertThat(callResult.retryable()).isTrue();
    }

    @Test
    void remoteErrorAndNullResultBecomeRetryableToolFailed() {
        FakePort errorPort = new FakePort();
        errorPort.result = new McpToolCallResult(true, "远端失败");
        FakePort nullPort = new FakePort();
        nullPort.result = null;

        ToolExecutionResult errorResult = new McpCallTool(errorPort).execute(CONTEXT,
                "{\"server\":\"docs\",\"tool\":\"search\"}");
        ToolExecutionResult nullResult = new McpCallTool(nullPort).execute(CONTEXT,
                "{\"server\":\"docs\",\"tool\":\"search\"}");

        assertThat(errorResult.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(errorResult.errorCode()).isEqualTo(ToolErrorCode.TOOL_FAILED);
        assertThat(errorResult.modelText()).contains("远端失败");
        assertThat(nullResult.status()).isEqualTo(ToolResultStatus.FAILED);
        assertThat(nullResult.errorCode()).isEqualTo(ToolErrorCode.TOOL_FAILED);
    }

    private static final class FakePort implements McpToolPort {

        boolean enabled = true;
        List<McpToolInfo> tools = List.of(
                new McpToolInfo("search", "搜索文档", true),
                new McpToolInfo("delete", "删除文档", false));
        McpToolCallResult result = new McpToolCallResult(false, "结果：java");
        RuntimeException listError;
        RuntimeException callError;
        final AtomicInteger listCount = new AtomicInteger();
        final AtomicInteger callCount = new AtomicInteger();
        final List<Map<String, Object>> receivedArguments = new ArrayList<>();

        @Override
        public boolean enabled() {
            return enabled;
        }

        @Override
        public List<String> serverNames() {
            return enabled ? List.of("docs") : List.of();
        }

        @Override
        public List<McpToolInfo> listTools(String server) {
            listCount.incrementAndGet();
            if (listError != null) {
                throw listError;
            }
            return tools;
        }

        @Override
        public McpToolCallResult callTool(String server, String tool, Map<String, Object> arguments) {
            callCount.incrementAndGet();
            receivedArguments.add(arguments);
            if (callError != null) {
                throw callError;
            }
            return result;
        }
    }
}
