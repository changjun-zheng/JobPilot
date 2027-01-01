package com.jobpilot.agent.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobpilot.agent.AgentRunner;
import com.jobpilot.ai.FinishReason;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * P0-e：SSE sink 在客户端断开时静默丢弃后续事件，不向运行抛异常。
 */
class SseAgentRunSinkTest {

    @Test
    void sendFailureMarksSinkClosedAndDropsLaterEventsWithoutThrowing() throws Exception {
        SseEmitter emitter = mock(SseEmitter.class);
        doThrow(new IOException("Broken pipe"))
                .when(emitter).send(any(SseEmitter.SseEventBuilder.class));
        SseAgentRunSink sink = new SseAgentRunSink(emitter, new ObjectMapper());
        AgentRunner.RunResult result = new AgentRunner.RunResult("trace-1", "conv-1", "job_copilot",
                "答案", FinishReason.STOP, List.of(), List.of(), List.of(), List.of());

        assertThatCode(() -> {
            sink.onStart("trace-1", "conv-1", "job_copilot");
            sink.onDelta("答");
            sink.onStep(new AgentRunner.Step(1, "model", "chat", 3, "ok", "答"));
            sink.onDone(result);
        }).doesNotThrowAnyException();

        assertThat(sink.isClosed()).isTrue();
        verify(emitter, times(1)).send(any(SseEmitter.SseEventBuilder.class));
    }
}
