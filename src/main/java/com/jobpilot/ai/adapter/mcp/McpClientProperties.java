package com.jobpilot.ai.adapter.mcp;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 外部 MCP 服务配置（P1 11.6，{@code jobpilot.mcp.*}）。
 * <p>
 * 默认 {@code enabled=false} 且不配置 server：不建立任何网络连接，也不影响应用启动。
 * 配置被视为管理员可信输入；模型只能选择这里已配置的服务名，不能传任意 URL。
 */
@ConfigurationProperties(prefix = "jobpilot.mcp")
public class McpClientProperties {

    public static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(10);
    public static final Duration DEFAULT_TOOL_CACHE_TTL = Duration.ofSeconds(30);

    private boolean enabled = false;
    private Duration requestTimeout = DEFAULT_REQUEST_TIMEOUT;
    private Duration toolCacheTtl = DEFAULT_TOOL_CACHE_TTL;
    private List<Server> servers = new ArrayList<>();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Duration getRequestTimeout() {
        return requestTimeout == null || requestTimeout.isZero() || requestTimeout.isNegative()
                ? DEFAULT_REQUEST_TIMEOUT : requestTimeout;
    }

    public void setRequestTimeout(Duration requestTimeout) {
        this.requestTimeout = requestTimeout == null || requestTimeout.isZero() || requestTimeout.isNegative()
                ? DEFAULT_REQUEST_TIMEOUT : requestTimeout;
    }

    public Duration getToolCacheTtl() {
        return toolCacheTtl == null || toolCacheTtl.isZero() || toolCacheTtl.isNegative()
                ? DEFAULT_TOOL_CACHE_TTL : toolCacheTtl;
    }

    public void setToolCacheTtl(Duration toolCacheTtl) {
        this.toolCacheTtl = toolCacheTtl == null || toolCacheTtl.isZero() || toolCacheTtl.isNegative()
                ? DEFAULT_TOOL_CACHE_TTL : toolCacheTtl;
    }

    public List<Server> getServers() {
        return servers;
    }

    public void setServers(List<Server> servers) {
        this.servers = servers == null ? new ArrayList<>() : servers;
    }

    /**
     * 有效服务表（稳定顺序）：trim 名称/URL，丢弃空白、非 http/https 或无法解析的 URL，
     * 同名服务只保留第一个。返回的是规范化后的副本，不修改原始绑定列表。
     */
    public Map<String, Server> effectiveServers() {
        Map<String, Server> effective = new LinkedHashMap<>();
        if (servers == null) {
            return effective;
        }
        for (Server server : servers) {
            if (server == null || !server.isEnabled()) {
                continue;
            }
            String name = server.getName() == null ? "" : server.getName().strip();
            String url = server.getUrl() == null ? "" : server.getUrl().strip();
            if (name.isEmpty() || url.isEmpty() || effective.containsKey(name) || !isHttpUrl(url)) {
                continue;
            }
            Server normalized = new Server();
            normalized.setName(name);
            normalized.setUrl(url);
            normalized.setEnabled(true);
            effective.put(name, normalized);
        }
        return effective;
    }

    private boolean isHttpUrl(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            return scheme != null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** 单个外部 MCP 服务配置 */
    public static class Server {

        private String name;
        private String url;
        private boolean enabled = true;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
