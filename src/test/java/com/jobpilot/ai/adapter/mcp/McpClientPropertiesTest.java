package com.jobpilot.ai.adapter.mcp;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class McpClientPropertiesTest {

    @Test
    void defaultsAreDisabledWithTenSecondTimeoutAndNoServers() {
        McpClientProperties props = new McpClientProperties();

        assertThat(props.isEnabled()).isFalse();
        assertThat(props.getRequestTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(props.getToolCacheTtl()).isEqualTo(Duration.ofSeconds(30));
        assertThat(props.effectiveServers()).isEmpty();
    }

    @Test
    void toolCacheTtlDefaultsAndFallsBackOnInvalidValues() {
        McpClientProperties props = new McpClientProperties();
        props.setToolCacheTtl(Duration.ZERO);
        assertThat(props.getToolCacheTtl()).isEqualTo(Duration.ofSeconds(30));
        props.setToolCacheTtl(Duration.ofSeconds(-1));
        assertThat(props.getToolCacheTtl()).isEqualTo(Duration.ofSeconds(30));
        props.setToolCacheTtl(null);
        assertThat(props.getToolCacheTtl()).isEqualTo(Duration.ofSeconds(30));
        props.setToolCacheTtl(Duration.ofSeconds(5));
        assertThat(props.getToolCacheTtl()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void nonPositiveOrNullTimeoutFallsBackToDefault() {
        McpClientProperties props = new McpClientProperties();

        props.setRequestTimeout(Duration.ZERO);
        assertThat(props.getRequestTimeout()).isEqualTo(Duration.ofSeconds(10));
        props.setRequestTimeout(Duration.ofSeconds(-1));
        assertThat(props.getRequestTimeout()).isEqualTo(Duration.ofSeconds(10));
        props.setRequestTimeout(null);
        assertThat(props.getRequestTimeout()).isEqualTo(Duration.ofSeconds(10));
        props.setRequestTimeout(Duration.ofSeconds(3));
        assertThat(props.getRequestTimeout()).isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    void effectiveServersTrimFilterInvalidAndKeepFirstDuplicate() {
        McpClientProperties props = new McpClientProperties();
        props.setServers(new ArrayList<>(List.of(
                server(" docs ", " https://docs.example.com/mcp ", true),
                server("evil", "ftp://files.example.com/mcp", true),
                server("blank-url", " ", true),
                server("", "https://empty.example.com/mcp", true),
                server("bad-uri", "http://", true),
                server("disabled", "https://disabled.example.com/mcp", false),
                server("docs", "https://other.example.com/mcp", true),
                server("local", "http://127.0.0.1:9090/mcp", true)
        )));

        Map<String, McpClientProperties.Server> effective = props.effectiveServers();

        assertThat(effective.keySet()).containsExactly("docs", "local");
        assertThat(effective.get("docs").getUrl()).isEqualTo("https://docs.example.com/mcp");
        assertThat(effective.get("local").getUrl()).isEqualTo("http://127.0.0.1:9090/mcp");
    }

    private McpClientProperties.Server server(String name, String url, boolean enabled) {
        McpClientProperties.Server server = new McpClientProperties.Server();
        server.setName(name);
        server.setUrl(url);
        server.setEnabled(enabled);
        return server;
    }
}
