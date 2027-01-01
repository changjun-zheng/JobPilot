package com.jobpilot.agent.tool;

import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;

class JobFetchToolTest {

    private final JobFetchTool tool = new JobFetchTool();
    private final ToolExecutionContext ctx =
            new ToolExecutionContext("tenant-a", "s1", "t1", "c1", ApprovalMode.AUTO);

    @Test
    void blocksLoopbackPrivateAndLinkLocalAddresses() throws Exception {
        assertThat(JobFetchTool.isBlockedAddress(InetAddress.getByName("127.0.0.1"))).isTrue();
        assertThat(JobFetchTool.isBlockedAddress(InetAddress.getByName("10.1.2.3"))).isTrue();
        assertThat(JobFetchTool.isBlockedAddress(InetAddress.getByName("192.168.1.1"))).isTrue();
        assertThat(JobFetchTool.isBlockedAddress(InetAddress.getByName("172.16.0.1"))).isTrue();
        assertThat(JobFetchTool.isBlockedAddress(InetAddress.getByName("169.254.169.254"))).isTrue();
        assertThat(JobFetchTool.isBlockedAddress(InetAddress.getByName("::1"))).isTrue();
        assertThat(JobFetchTool.isBlockedAddress(InetAddress.getByName("8.8.8.8"))).isFalse();
    }

    @Test
    void rejectsLocalhostAndNonHttpUrlsBeforeNetworkCall() {
        ToolExecutionResult local = tool.execute(ctx, "{\"url\":\"http://127.0.0.1:8080/admin\"}");
        assertThat(local.status().name()).isEqualTo("FAILED");
        assertThat(local.modelText()).contains("禁止访问");

        ToolExecutionResult file = tool.execute(ctx, "{\"url\":\"file:///etc/passwd\"}");
        assertThat(file.status().name()).isEqualTo("FAILED");
        assertThat(file.modelText()).contains("http/https");
    }

    @Test
    void stripsScriptsAndMarkupFromHtml() {
        String text = JobFetchTool.htmlToText(
                "<html><script>alert(1)</script><style>x{}</style><body><h1>Java 后端</h1><p>要求 &amp; 熟悉 Spring</p></body></html>");
        assertThat(text).contains("Java 后端").contains("要求 & 熟悉 Spring").doesNotContain("alert");
    }
}
