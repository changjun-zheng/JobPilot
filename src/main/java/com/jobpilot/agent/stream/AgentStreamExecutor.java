package com.jobpilot.agent.stream;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import com.jobpilot.common.RequestId;
import com.jobpilot.security.UserContext;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 流式 Agent 任务的专用有界线程池（P0-e）。
 * <p>
 * 流式任务脱离请求线程后，{@link UserContext} 与 MDC 不会自动穿透；这里在任务开始时显式
 * 注入提交者的租户与请求 ID，并在 finally 中清理，避免线程复用造成跨租户串数据。
 * 队列或线程池满时以 {@code RATE_LIMITED} 拒绝。
 * </p>
 */
@Component
public class AgentStreamExecutor {

    private static final Logger log = LoggerFactory.getLogger(AgentStreamExecutor.class);

    private final ThreadPoolExecutor executor;

    public AgentStreamExecutor(AgentStreamProperties properties) {
        CustomizableThreadFactory threadFactory = new CustomizableThreadFactory("agent-stream-");
        this.executor = new ThreadPoolExecutor(
                properties.poolSize(), properties.poolSize(),
                0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(properties.queueCapacity()),
                threadFactory);
    }

    /**
     * 提交异步流式任务。
     *
     * @throws ApiException 线程池与队列都满时抛 {@code RATE_LIMITED}
     */
    public void submit(String userId, String requestId, Runnable task) {
        try {
            executor.execute(() -> {
                UserContext.set(userId);
                if (requestId == null || requestId.isBlank()) {
                    MDC.remove(RequestId.MDC_KEY);
                } else {
                    MDC.put(RequestId.MDC_KEY, requestId);
                }
                try {
                    task.run();
                } catch (RuntimeException e) {
                    log.error("流式 Agent 任务执行异常 userId={} requestId={}", userId, requestId, e);
                } finally {
                    UserContext.clear();
                    MDC.remove(RequestId.MDC_KEY);
                }
            });
        } catch (RejectedExecutionException e) {
            throw new ApiException(ErrorCode.RATE_LIMITED, "当前对话请求较多，请稍后重试");
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warn("流式 Agent 线程池未在 5 秒内完全终止");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
