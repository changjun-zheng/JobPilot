package com.jobpilot.agent.stream;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 流式运行配置（{@code jobpilot.agent.stream.*}，P0-e）。
 * <p>缺省值：线程数 4、队列 20、超时 120 秒。</p>
 */
@ConfigurationProperties(prefix = "jobpilot.agent.stream")
public record AgentStreamProperties(
        int poolSize,
        int queueCapacity,
        Duration timeout
) {

    public static final int DEFAULT_POOL_SIZE = 4;
    public static final int DEFAULT_QUEUE_CAPACITY = 20;
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(120);

    public AgentStreamProperties {
        poolSize = poolSize <= 0 ? DEFAULT_POOL_SIZE : poolSize;
        queueCapacity = queueCapacity <= 0 ? DEFAULT_QUEUE_CAPACITY : queueCapacity;
        timeout = timeout == null || timeout.isNegative() || timeout.isZero()
                ? DEFAULT_TIMEOUT : timeout;
    }
}
