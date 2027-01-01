package com.jobpilot.agent.guard;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 用户级固定窗口限流（Redis）。
 *
 * <p>key：{@code jp:rl:{scene}:{userId}:{epochMinute}}；INCR 后首次设置 60s 过期。
 * Redis 异常时 fail-open（记 warn 放行）——与 {@code TokenBlacklistService} 的可用性取舍一致：
 * 限流是保护措施，不能因 Redis 抖动把所有对话请求打死。
 */
@Component
public class UserRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(UserRateLimiter.class);

    private final StringRedisTemplate redis;
    private final GuardrailProperties props;

    public UserRateLimiter(StringRedisTemplate redis, GuardrailProperties props) {
        this.redis = redis;
        this.props = props;
    }

    public boolean tryAcquire(String userId, GuardScene scene) {
        long epochMinute = System.currentTimeMillis() / 60_000L;
        String key = key(userId, scene, epochMinute);
        try {
            Long count = redis.opsForValue().increment(key);
            if (count == null) {
                return true;
            }
            if (count == 1L) {
                redis.expire(key, Duration.ofSeconds(60));
            }
            return count <= props.rateLimitPerMinute();
        } catch (RuntimeException e) {
            log.warn("SECURITY 限流存储不可用，按放行处理（fail-open）scene={}", scene);
            return true;
        }
    }

    static String key(String userId, GuardScene scene, long epochMinute) {
        return "jp:rl:" + scene.name() + ":" + userId + ":" + epochMinute;
    }
}
