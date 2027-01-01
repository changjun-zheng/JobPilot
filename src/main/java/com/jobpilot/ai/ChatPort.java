package com.jobpilot.ai;

/**
 * 对话生成端口。
 * <p>
 * <b>端口不执行工具。</b>{@link #chat} 只会带回模型的 {@link ToolCall} 请求，
 * 执行由 {@code AgentRunner} 负责——预算、trace、租户上下文注入与 HITL 短路都必须在端口之外。
 * <p>
 * I-0 时代还有一个单轮便捷方法 {@code complete(systemPrompt, userPrompt)}；I-3c 起问答链路
 * 也改走 {@link #chat}——用量计量需要带回 {@link ChatCompletion#usage()}，String 返回值装不下，
 * 而为计量再造一个「会返回用量的 complete」就是两个几乎相同的端口方法。没有调用方的端口方法
 * 按项目约定删除，不留死接口。
 */
public interface ChatPort {

    /** 对话补全；可能带回工具调用请求，但<b>不执行</b>它们 */
    ChatCompletion chat(ChatRequest request);

    /**
     * 流式对话补全（P0-e）：增量文本经 {@code listener} 按到达顺序回调，
     * 返回聚合完成的 {@link ChatCompletion}（content / toolCalls / finishReason / usage 与同步同形）。
     * <p>默认实现退化为非流式单参调用且不回调 listener——旧 fake/mock 无需改动。
     * 需要「无增量时也给出完整答案」的调用方（如流式 runner）应在拿到结果后按需补发单分片。</p>
     */
    default ChatCompletion chat(ChatRequest request, ChatDeltaListener listener) {
        return chat(request);
    }
}
