package com.jobpilot.agent.context;

import com.jobpilot.ai.AgentMessage;

import java.util.List;

/**
 * 编排层备齐的上下文输入（P0-b）。
 * <p>
 * 本 record 不依赖数据库/Mapper：{@code AgentChatService} 负责查摘要、窗口与记忆召回，
 * 再把结果装入这里交给 {@code ContextAssembler} 纯函数装配。
 */
public record ContextInputs(
        List<String> systemAddenda,
        String conversationSummary,
        List<AgentMessage> priorMessages,
        List<MemoryItem> profileMemories,
        List<MemoryItem> relatedMemories
) {

    public ContextInputs {
        systemAddenda = systemAddenda == null ? List.of() : List.copyOf(systemAddenda);
        priorMessages = priorMessages == null ? List.of() : List.copyOf(priorMessages);
        profileMemories = profileMemories == null ? List.of() : List.copyOf(profileMemories);
        relatedMemories = relatedMemories == null ? List.of() : List.copyOf(relatedMemories);
    }

    public static ContextInputs empty() {
        return new ContextInputs(List.of(), null, List.of(), List.of(), List.of());
    }
}
