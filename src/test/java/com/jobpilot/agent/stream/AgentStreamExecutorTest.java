package com.jobpilot.agent.stream;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import com.jobpilot.common.RequestId;
import com.jobpilot.security.UserContext;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P0-e：流式专用线程池的租户/MDC 传递清理与队列满拒绝。
 */
class AgentStreamExecutorTest {

    @Test
    void passesTenantAndRequestIdToWorkerAndReusesThreadWithoutLeakingPreviousTenant() throws Exception {
        AgentStreamExecutor executor = new AgentStreamExecutor(
                new AgentStreamProperties(1, 4, Duration.ofSeconds(10)));
        try {
            AtomicReference<String> tenant = new AtomicReference<>();
            AtomicReference<String> requestId = new AtomicReference<>();
            AtomicReference<String> threadName = new AtomicReference<>();
            CountDownLatch firstDone = new CountDownLatch(1);
            executor.submit("tenant-a", "req-a", () -> {
                tenant.set(UserContext.get());
                requestId.set(MDC.get(RequestId.MDC_KEY));
                threadName.set(Thread.currentThread().getName());
                firstDone.countDown();
            });
            assertThat(firstDone.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(tenant).hasValue("tenant-a");
            assertThat(requestId).hasValue("req-a");
            assertThat(threadName.get()).startsWith("agent-stream-");

            AtomicReference<String> secondTenant = new AtomicReference<>();
            AtomicReference<String> secondRequestId = new AtomicReference<>();
            CountDownLatch secondDone = new CountDownLatch(1);
            executor.submit("tenant-b", "req-b", () -> {
                secondTenant.set(UserContext.get());
                secondRequestId.set(MDC.get(RequestId.MDC_KEY));
                secondDone.countDown();
            });
            assertThat(secondDone.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(secondTenant).hasValue("tenant-b");
            assertThat(secondRequestId).hasValue("req-b");
            // 提交线程（测试线程）从未被写入租户上下文
            assertThat(UserContext.get()).isNull();
            assertThat(MDC.get(RequestId.MDC_KEY)).isNull();
        } finally {
            executor.shutdown();
        }
    }

    @Test
    void taskExceptionStillCleansContextBeforeNextReusedThreadRun() throws Exception {
        AgentStreamExecutor executor = new AgentStreamExecutor(
                new AgentStreamProperties(1, 2, Duration.ofSeconds(10)));
        try {
            CountDownLatch failed = new CountDownLatch(1);
            executor.submit("tenant-a", "req-a", () -> {
                try {
                    throw new IllegalStateException("boom");
                } finally {
                    failed.countDown();
                }
            });
            assertThat(failed.await(3, TimeUnit.SECONDS)).isTrue();

            AtomicReference<String> tenant = new AtomicReference<>();
            AtomicReference<String> requestId = new AtomicReference<>();
            CountDownLatch next = new CountDownLatch(1);
            executor.submit("tenant-b", "req-b", () -> {
                tenant.set(UserContext.get());
                requestId.set(MDC.get(RequestId.MDC_KEY));
                next.countDown();
            });
            assertThat(next.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(tenant).hasValue("tenant-b");
            assertThat(requestId).hasValue("req-b");
        } finally {
            executor.shutdown();
        }
    }

    @Test
    void rejectsWithRateLimitedWhenPoolAndQueueAreFull() throws Exception {
        AgentStreamExecutor executor = new AgentStreamExecutor(
                new AgentStreamProperties(1, 1, Duration.ofSeconds(10)));
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            executor.submit("tenant-a", "req-1", () -> {
                started.countDown();
                try {
                    release.await(3, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            assertThat(started.await(3, TimeUnit.SECONDS)).isTrue();
            // 第二个任务占满队列
            executor.submit("tenant-b", "req-2", () -> { });

            assertThatThrownBy(() -> executor.submit("tenant-c", "req-3", () -> { }))
                    .isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).code())
                    .isEqualTo(ErrorCode.RATE_LIMITED);
        } finally {
            release.countDown();
            executor.shutdown();
        }
    }

    @Test
    void propertiesFallBackToDefaultsWhenUnset() {
        AgentStreamProperties props = new AgentStreamProperties(0, 0, null);
        assertThat(props.poolSize()).isEqualTo(4);
        assertThat(props.queueCapacity()).isEqualTo(20);
        assertThat(props.timeout()).isEqualTo(Duration.ofSeconds(120));
    }
}
