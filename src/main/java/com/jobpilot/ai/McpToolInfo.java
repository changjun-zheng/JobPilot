package com.jobpilot.ai;

/**
 * MCP 服务暴露的一个工具的描述（不含任何 Spring AI / MCP SDK 类型）。
 *
 * @param name        工具名（远端原始名称）
 * @param description 工具说明；远端未提供时为空串
 * @param readOnly    远端是否声明 readOnlyHint=true；只有只读工具允许被调用
 */
public record McpToolInfo(String name, String description, boolean readOnly) {

    public McpToolInfo {
        name = name == null ? "" : name;
        description = description == null ? "" : description;
    }
}
