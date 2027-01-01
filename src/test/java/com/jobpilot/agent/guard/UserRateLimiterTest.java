package com.jobpilot.agent.guard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserRateLimiterTest {

    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private UserRateLimiter limiter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        limiter = new UserRateLimiter(redis, new GuardrailProperties(8000, 3, true, true, true));
    }

    @Test
    void allowsFirstNAndRejectsNPlusOneInSameWindow() {
        when(valueOps.increment(anyString())).thenReturn(1L, 2L, 3L, 4L);

        assertThat(limiter.tryAcquire("u1", GuardScene.AGENT_CHAT)).isTrue();
        assertThat(limiter.tryAcquire("u1", GuardScene.AGENT_CHAT)).isTrue();
        assertThat(limiter.tryAcquire("u1", GuardScene.AGENT_CHAT)).isTrue();
        assertThat(limiter.tryAcquire("u1", GuardScene.AGENT_CHAT)).isFalse();
    }

    @Test
    void keyContainsSceneUserAndMinuteBucketAndExpiresOnlyOnFirstIncrement() {
        when(valueOps.increment(anyString())).thenReturn(1L, 2L);

        limiter.tryAcquire("user-9", GuardScene.INTERVIEW);
        limiter.tryAcquire("user-9", GuardScene.INTERVIEW);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOps, org.mockito.Mockito.times(2)).increment(keyCaptor.capture());
        String key = keyCaptor.getAllValues().get(0);
        assertThat(key).matches("jp:rl:INTERVIEW:user-9:\\d+");
        assertThat(keyCaptor.getAllValues().get(1)).isEqualTo(key);
        verify(redis, org.mockito.Mockito.times(1))
                .expire(eq(key), eq(Duration.ofSeconds(60)));
    }

    @Test
    void redisFailureFailsOpen() {
        when(valueOps.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(limiter.tryAcquire("u1", GuardScene.AGENT_CHAT)).isTrue();
    }
}
