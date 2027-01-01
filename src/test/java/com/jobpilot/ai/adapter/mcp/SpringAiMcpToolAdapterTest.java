package com.jobpilot.ai.adapter.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobpilot.ai.McpToolCallResult;
import com.jobpilot.ai.McpToolInfo;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpringAiMcpToolAdapterTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HttpServer server;
    private McpClientProperties properties;
    private SpringAiMcpToolAdapter adapter;
    private final List<String> methods = new ArrayList<>();
    private final AtomicReference<String> lastCallBody = new AtomicReference<>();

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/mcp", this::handle);
        server.start();

        properties = new McpClientProperties();
        properties.setEnabled(true);
        properties.setRequestTimeout(Duration.ofSeconds(3));
        McpClientProperties.Server docs = new McpClientProperties.Server();
        docs.setName("docs");
        docs.setUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/mcp");
        properties.setServers(List.of(docs));
        adapter = new SpringAiMcpToolAdapter(properties);
    }

    @AfterEach
    void tearDown() {
        if (adapter != null) {
            adapter.close();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void disabledAdapterExposesNoServersAndRejectsCalls() {
        properties.setEnabled(false);

        assertThat(adapter.enabled()).isFalse();
        assertThat(adapter.serverNames()).isEmpty();
        assertThatThrownBy(() -> adapter.listTools("docs"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MCP 未启用");
    }

    @Test
    void unknownServerIsRejectedBeforeAnyConnection() {
        assertThat(adapter.serverNames()).containsExactly("docs");
        assertThatThrownBy(() -> adapter.callTool("ghost", "search", Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ghost");
    }

    @Test
    void listsToolsWithReadOnlyFlagAndCallsTextToolOverStreamableHttp() {
        List<McpToolInfo> tools = adapter.listTools("docs");

        assertThat(tools).extracting(McpToolInfo::name).containsExactly("search", "delete");
        assertThat(tools).extracting(McpToolInfo::readOnly).containsExactly(true, false);
        assertThat(tools.get(0).description()).isEqualTo("搜索文档");

        McpToolCallResult result = adapter.callTool("docs", "search", Map.of("q", "java"));

        assertThat(result.error()).isFalse();
        assertThat(result.text()).isEqualTo("结果：java");
        assertThat(methods).contains("initialize", "tools/list", "tools/call");
        assertThat(lastCallBody.get()).contains("\"name\":\"search\"").contains("\"q\":\"java\"");
    }

    @Test
    void remoteToolErrorIsReportedAsErrorFlag() {
        McpToolCallResult result = adapter.callTool("docs", "fail", Map.of());

        assertThat(result.error()).isTrue();
        assertThat(result.text()).isEqualTo("远端失败");
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        JsonNode request = body.isBlank() ? MAPPER.createObjectNode() : MAPPER.readTree(body);
        String method = request.path("method").asText("");
        if (!method.isEmpty()) {
            methods.add(method);
        }
        // 通知（无 id）按 Streamable HTTP 返回 202
        if (!request.has("id") || request.get("id").isNull()) {
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
            return;
        }
        String id = request.get("id").toString();
        String result;
        if ("initialize".equals(method)) {
            String requestedVersion = request.path("params").path("protocolVersion").asText("2025-06-18");
            result = "{\"protocolVersion\":\"" + requestedVersion + "\","
                    + "\"capabilities\":{\"tools\":{}},"
                    + "\"serverInfo\":{\"name\":\"fake\",\"version\":\"1.0.0\"}}";
            exchange.getResponseHeaders().add("Mcp-Session-Id", "test-session");
        } else if ("tools/list".equals(method)) {
            result = "{\"tools\":["
                    + "{\"name\":\"search\",\"description\":\"搜索文档\",\"inputSchema\":{\"type\":\"object\"},"
                    + "\"annotations\":{\"readOnlyHint\":true}},"
                    + "{\"name\":\"delete\",\"description\":\"删除文档\",\"inputSchema\":{\"type\":\"object\"},"
                    + "\"annotations\":{\"readOnlyHint\":false}}"
                    + "]}";
        } else if ("tools/call".equals(method)) {
            lastCallBody.set(body);
            String tool = request.path("params").path("name").asText("");
            if ("fail".equals(tool)) {
                result = "{\"content\":[{\"type\":\"text\",\"text\":\"远端失败\"}],\"isError\":true}";
            } else {
                String q = request.path("params").path("arguments").path("q").asText("");
                result = "{\"content\":[{\"type\":\"text\",\"text\":\"结果：" + q + "\"}],\"isError\":false}";
            }
        } else {
            result = "{}";
        }
        byte[] payload = ("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":" + result + "}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, payload.length);
        exchange.getResponseBody().write(payload);
        exchange.close();
    }
}
