package com.jobpilot.agent.context;

import com.jobpilot.ai.AgentMessage;

import java.util.List;

/**
 * {@code ContextAssembler} 的输出（P0-b）。
 *
 * @param messages             最终发给模型的上下文消息（L1~L7）
 * @param estimatedTokens      对 messages 的 token 估算
 * @param droppedPriorMessages 预算裁剪时丢弃的窗口消息条数
 * @param droppedMemories      是否丢弃过记忆条目（L4 或 L2）
 * @param truncatedAddenda     L5 附加 System 块是否被截断过
 * @param droppedSummary       L3 摘要是否被截断或丢弃过
 */
public record AssembledContext(
        List<AgentMessage> messages,
        int estimatedTokens,
        int droppedPriorMessages,
        boolean droppedMemories,
        boolean truncatedAddenda,
        boolean droppedSummary
) {

    public AssembledContext {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }

    /** 是否发生过任何预算裁剪（用于决定是否记 context-compaction trace step） */
    public boolean compacted() {
        return droppedPriorMessages > 0 || droppedMemories || truncatedAddenda || droppedSummary;
    }
}
