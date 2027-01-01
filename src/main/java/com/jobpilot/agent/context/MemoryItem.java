package com.jobpilot.agent.context;

/**
 * 单条长期记忆的上下文视图（P0-b/c）。
 * <p>
 * 与持久化实体解耦：{@code ContextAssembler} 是纯函数，只认这个不可变三元组。
 */
public record MemoryItem(String type, String content, String note) {
}
