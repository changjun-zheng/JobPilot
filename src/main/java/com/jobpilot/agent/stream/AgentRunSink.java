package com.jobpilot.agent.stream;

import com.jobpilot.agent.AgentRunner;

/**
 * Agent 运行事件接收端（P0-e）。
 * <p>
 * 同步运行使用 {@link #NOOP}；SSE 流式运行使用 {@code SseAgentRunSink}。
 * 事件顺序：{@code onStart → onDelta* → onStep* → onDone}；编排层异常时由编排层调用
 * {@code onError}。实现必须自行吞掉传输侧异常，不能反向打断 Agent 运行。
 * </p>
 */
public interface AgentRunSink {

    boolean isStreaming();

    void onStart(String traceId, String conversationId, String agentId);

    void onDelta(String text);

    void onStep(AgentRunner.Step step);

    void onDone(AgentRunner.RunResult result);

    void onError(String code, String message);

    /** 同步运行的空接收端 */
    AgentRunSink NOOP = new AgentRunSink() {
        @Override
        public boolean isStreaming() {
            return false;
        }

        @Override
        public void onStart(String traceId, String conversationId, String agentId) {
        }

        @Override
        public void onDelta(String text) {
        }

        @Override
        public void onStep(AgentRunner.Step step) {
        }

        @Override
        public void onDone(AgentRunner.RunResult result) {
        }

        @Override
        public void onError(String code, String message) {
        }
    };
}
