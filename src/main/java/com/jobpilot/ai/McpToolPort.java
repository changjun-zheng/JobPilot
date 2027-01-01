package com.jobpilot.ai;

import java.util.List;
import java.util.Map;

/**
 * MCP（Model Context Protocol）只读工具访问端口（P1 11.6）。
 * <p>
 * 业务层（{@code agent.tool.McpCallTool}）只依赖本接口与 JobPilot 自定义 record；
 * Spring AI MCP / MCP Java SDK 的类型只能出现在 {@code ai.adapter.mcp}。
 * 适配器负责服务发现、只读元数据映射、传输异常向上抛出（由工具统一归为可重试失败）。
 */
public interface McpToolPort {

    /** MCP 能力是否启用（配置总开关）；关闭时不建立任何远端连接 */
    boolean enabled();

    /** 当前已启用且配置有效的服务名（稳定顺序） */
    List<String> serverNames();

    /**
     * 列出指定服务暴露的全部工具（含是否只读），不修改远端状态。
     *
     * @throws IllegalArgumentException 服务名不在 {@link #serverNames()} 中
     * @throws RuntimeException 传输/协议失败（由调用方转成工具失败）
     */
    List<McpToolInfo> listTools(String server);

    /**
     * 调用指定服务上的指定工具。
     *
     * @param arguments 已解析为 Map 的 JSON 参数（不可为 null）
     * @throws IllegalArgumentException 服务名不在 {@link #serverNames()} 中
     * @throws RuntimeException 传输/协议失败（由调用方转成工具失败）
     */
    McpToolCallResult callTool(String server, String tool, Map<String, Object> arguments);
}
