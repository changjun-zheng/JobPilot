package com.jobpilot.ai.adapter.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobpilot.ai.McpToolCallResult;
import com.jobpilot.ai.McpToolInfo;
import com.jobpilot.ai.McpToolPort;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MCP 只读工具端口适配器（P1 11.6）：Spring AI MCP / MCP SDK 类型只允许出现在本包。
 * <p>
 * 每个有效配置服务在首次使用时懒创建 {@link McpSyncClient}（Streamable HTTP）并完成
 * {@code initialize()}；调用失败时丢弃该客户端，下次请求重新初始化，避免卡死在失效会话上。
 * 关闭总开关时不读取配置也不建立连接。
 */
@Component
public class SpringAiMcpToolAdapter implements McpToolPort {

    private static final Logger log = LoggerFactory.getLogger(SpringAiMcpToolAdapter.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final McpClientProperties properties;
    private final Map<String, McpSyncClient> clients = new ConcurrentHashMap<>();
    private final Object initLock = new Object();

    public SpringAiMcpToolAdapter(McpClientProperties properties) {
        this.properties = properties == null ? new McpClientProperties() : properties;
    }

    @Override
    public boolean enabled() {
        return properties.isEnabled();
    }

    @Override
    public List<String> serverNames() {
        if (!properties.isEnabled()) {
            return List.of();
        }
        return List.copyOf(properties.effectiveServers().keySet());
    }

    @Override
    public List<McpToolInfo> listTools(String server) {
        McpSyncClient client = clientFor(server);
        try {
            McpSchema.ListToolsResult result = client.listTools();
            List<McpSchema.Tool> tools = result == null || result.tools() == null
                    ? List.of() : result.tools();
            List<McpToolInfo> infos = new ArrayList<>(tools.size());
            for (McpSchema.Tool tool : tools) {
                if (tool == null || tool.name() == null || tool.name().isBlank()) {
                    continue;
                }
                boolean readOnly = tool.annotations() != null
                        && Boolean.TRUE.equals(tool.annotations().readOnlyHint());
                infos.add(new McpToolInfo(tool.name(), tool.description(), readOnly));
            }
            return List.copyOf(infos);
        } catch (RuntimeException e) {
            invalidate(server);
            throw e;
        }
    }

    @Override
    public McpToolCallResult callTool(String server, String tool, Map<String, Object> arguments) {
        McpSyncClient client = clientFor(server);
        Map<String, Object> safeArguments = arguments == null
                ? Map.of() : new LinkedHashMap<>(arguments);
        try {
            McpSchema.CallToolResult result = client.callTool(
                    new McpSchema.CallToolRequest(tool, safeArguments));
            boolean error = result != null && Boolean.TRUE.equals(result.isError());
            return new McpToolCallResult(error, extractText(result));
        } catch (RuntimeException e) {
            invalidate(server);
            throw e;
        }
    }

    @PreDestroy
    public void close() {
        clients.values().forEach(this::closeQuietly);
        clients.clear();
    }

    private McpSyncClient clientFor(String server) {
        if (!properties.isEnabled()) {
            throw new IllegalArgumentException("MCP 未启用");
        }
        McpClientProperties.Server configured = properties.effectiveServers().get(server);
        if (configured == null) {
            throw new IllegalArgumentException("未知或未启用的 MCP 服务：" + server);
        }
        McpSyncClient existing = clients.get(server);
        if (existing != null) {
            return existing;
        }
        synchronized (initLock) {
            existing = clients.get(server);
            if (existing != null) {
                return existing;
            }
            McpSyncClient created = null;
            try {
                java.net.URI uri = java.net.URI.create(configured.getUrl());
                String baseUrl = uri.getScheme() + "://" + uri.getRawAuthority();
                String endpoint = uri.getRawPath() == null || uri.getRawPath().isBlank() ? "/" : uri.getRawPath();
                if (uri.getRawQuery() != null && !uri.getRawQuery().isBlank()) {
                    endpoint = endpoint + "?" + uri.getRawQuery();
                }
                HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport
                        .builder(baseUrl)
                        .endpoint(endpoint)
                        .openConnectionOnStartup(false)
                        .connectTimeout(properties.getRequestTimeout())
                        .build();
                created = McpClient.sync(transport)
                        .requestTimeout(properties.getRequestTimeout())
                        .initializationTimeout(properties.getRequestTimeout())
                        .build();
                created.initialize();
                clients.put(server, created);
                return created;
            } catch (RuntimeException e) {
                if (created != null) {
                    closeQuietly(created);
                }
                log.warn("MCP 服务初始化失败 server={}: {}", server, e.getClass().getSimpleName());
                throw e;
            }
        }
    }

    private void invalidate(String server) {
        McpSyncClient broken = clients.remove(server);
        if (broken != null) {
            closeQuietly(broken);
        }
    }

    private String extractText(McpSchema.CallToolResult result) {
        if (result == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        if (result.content() != null) {
            for (McpSchema.Content content : result.content()) {
                if (content instanceof McpSchema.TextContent textContent) {
                    if (text.length() > 0) {
                        text.append('\n');
                    }
                    text.append(textContent.text() == null ? "" : textContent.text());
                } else if (content != null && content.type() != null) {
                    if (text.length() > 0) {
                        text.append('\n');
                    }
                    text.append("[非文本内容: ").append(content.type()).append(']');
                }
            }
        }
        if (text.length() == 0 && result.structuredContent() != null) {
            try {
                return MAPPER.writeValueAsString(result.structuredContent());
            } catch (Exception e) {
                return String.valueOf(result.structuredContent());
            }
        }
        return text.toString();
    }

    private void closeQuietly(McpSyncClient client) {
        try {
            client.closeGracefully();
        } catch (RuntimeException e) {
            log.debug("关闭 MCP 客户端时忽略异常: {}", e.getClass().getSimpleName());
        }
    }
}
