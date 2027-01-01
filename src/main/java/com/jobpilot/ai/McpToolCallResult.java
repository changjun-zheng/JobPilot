package com.jobpilot.ai;

/**
 * 一次 MCP 工具调用的协议结果（不含任何 SDK 类型）。
 *
 * @param error 远端返回 {@code isError=true} 时为 true
 * @param text  拼接后的文本结果（远端只返回结构化内容时为其 JSON 文本）；可能为空串
 */
public record McpToolCallResult(boolean error, String text) {

    public McpToolCallResult {
        text = text == null ? "" : text;
    }
}
