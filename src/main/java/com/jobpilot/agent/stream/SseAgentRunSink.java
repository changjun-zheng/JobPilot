package com.jobpilot.agent.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobpilot.agent.AgentRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把 Agent 运行事件写成命名 SSE 事件（P0-e）。
 * <p>
 * 客户端断开或超时导致 {@link SseEmitter#send} 失败时，本类只标记 closed 并丢弃后续事件，
 * 绝不把传输异常抛回 {@code AgentRunner}——运行仍需完成落库。
 * </p>
 */
public class SseAgentRunSink implements AgentRunSink {

    private static final Logger log = LoggerFactory.getLogger(SseAgentRunSink.class);

    private final SseEmitter emitter;
    private final ObjectMapper mapper;
    private volatile boolean closed;

    public SseAgentRunSink(SseEmitter emitter, ObjectMapper mapper) {
        this.emitter = emitter;
        this.mapper = mapper;
    }

    public boolean isClosed() {
        return closed;
    }

    @Override
    public boolean isStreaming() {
        return true;
    }

    @Override
    public void onStart(String traceId, String conversationId, String agentId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("traceId", traceId);
        data.put("conversationId", conversationId);
        data.put("agentId", agentId);
        send("start", data);
    }

    @Override
    public void onDelta(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("text", text);
        send("delta", data);
    }

    @Override
    public void onStep(AgentRunner.Step step) {
        if (step == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("iteration", step.iteration());
        data.put("kind", step.kind());
        data.put("name", step.name());
        data.put("durationMs", step.durationMs());
        data.put("status", step.status());
        data.put("summary", step.summary());
        send("step", data);
    }

    @Override
    public void onDone(AgentRunner.RunResult result) {
        if (result == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("traceId", result.traceId());
        data.put("conversationId", result.conversationId());
        data.put("agentId", result.agentId());
        data.put("answer", result.answer());
        data.put("finishReason", result.finishReason() == null ? null : result.finishReason().name());
        List<Map<String, Object>> steps = new ArrayList<>(result.steps().size());
        for (AgentRunner.Step step : result.steps()) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("iteration", step.iteration());
            view.put("kind", step.kind());
            view.put("name", step.name());
            view.put("durationMs", step.durationMs());
            view.put("status", step.status());
            view.put("summary", step.summary());
            steps.add(view);
        }
        data.put("steps", steps);
        data.put("draftIds", result.draftIds());
        data.put("guardrailEvents", result.guardrailEvents());
        data.put("citations", result.citations());
        send("done", data);
    }

    @Override
    public void onError(String code, String message) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("code", code);
        data.put("message", message);
        send("error", data);
    }

    private void send(String event, Object payload) {
        if (closed) {
            return;
        }
        try {
            String json = mapper.writeValueAsString(payload);
            emitter.send(SseEmitter.event().name(event).data(json));
        } catch (IOException | IllegalStateException e) {
            if (!closed) {
                closed = true;
                log.info("SSE 客户端连接已断开，后续事件丢弃（运行继续）event={}", event);
            }
        } catch (RuntimeException e) {
            if (!closed) {
                closed = true;
                log.warn("SSE 事件发送失败，后续事件丢弃（运行继续）event={}", event, e);
            }
        }
    }
}
