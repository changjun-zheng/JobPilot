package com.jobpilot.security;

import com.jobpilot.agent.stream.AgentStreamExecutor;
import com.jobpilot.support.MySqlIntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class ThreadLocalCleanupTest extends MySqlIntegrationTestBase {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private AgentStreamExecutor agentStreamExecutor;

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void businessExceptionStillClearsContextBeforeNextRequest() throws Exception {
        mockMvc.perform(get("/api/v1/knowledge/documents/not-found")
                        .header("Authorization", "Bearer " + jwtService.issue("tenant-a")))
                .andExpect(status().isNotFound());
        assertThat(UserContext.get()).isNull();

        mockMvc.perform(get("/api/v1/knowledge/documents/not-found")
                        .header("Authorization", "Bearer " + jwtService.issue("tenant-b")))
                .andExpect(status().isNotFound());
        assertThat(UserContext.get()).isNull();
    }

    @Test
    void streamingExecutorPropagatesEachTenantAndNeverPollutesRequestThread() throws Exception {
        CountDownLatch done = new CountDownLatch(2);
        AtomicReference<String> first = new AtomicReference<>();
        AtomicReference<String> second = new AtomicReference<>();
        agentStreamExecutor.submit("tenant-stream-a", "req-stream-a", () -> {
            first.set(UserContext.get());
            done.countDown();
        });
        agentStreamExecutor.submit("tenant-stream-b", "req-stream-b", () -> {
            second.set(UserContext.get());
            done.countDown();
        });

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(first).hasValue("tenant-stream-a");
        assertThat(second).hasValue("tenant-stream-b");
        assertThat(UserContext.get()).isNull();
    }

    @Test
    void rejectedAuthenticationNeverLeavesAContext() throws Exception {
        mockMvc.perform(get("/api/v1/knowledge/documents/not-found"))
                .andExpect(status().isUnauthorized());
        assertThat(UserContext.get()).isNull();

        mockMvc.perform(get("/api/v1/knowledge/documents/not-found")
                        .header("Authorization", "Bearer malformed"))
                .andExpect(status().isUnauthorized());
        assertThat(UserContext.get()).isNull();
    }
}
