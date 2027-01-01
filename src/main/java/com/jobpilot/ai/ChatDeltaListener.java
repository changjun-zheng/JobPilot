package com.jobpilot.ai;

/**
 * 流式文本增量回调（P0-e）。
 * <p>适配器每拿到一段非空文本增量就按到达顺序回调一次；回调实现不得阻塞模型流。</p>
 */
@FunctionalInterface
public interface ChatDeltaListener {

    void onDelta(String delta);

    /** 空监听：不需要增量文本的调用方（同步路径/测试）使用 */
    ChatDeltaListener NONE = delta -> { };
}
