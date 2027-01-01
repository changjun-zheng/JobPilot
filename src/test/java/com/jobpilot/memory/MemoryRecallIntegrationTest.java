package com.jobpilot.memory;

import com.jobpilot.agent.context.MemoryItem;
import com.jobpilot.domain.MemoryType;
import com.jobpilot.security.UserContext;
import com.jobpilot.support.MySqlIntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("local")
@Transactional
class MemoryRecallIntegrationTest extends MySqlIntegrationTestBase {

    @Autowired
    private MemoryRecallService recallService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String tenantA;
    private String tenantB;
    private String activeJobA;
    private String activeWeaknessA;
    private String archivedA;
    private String activeJobB;

    @BeforeEach
    void setUp() {
        tenantA = "recall-a-" + UUID.randomUUID();
        tenantB = "recall-b-" + UUID.randomUUID();
        activeJobA = seed(tenantA, "JOB_PREFERENCE", "目标杭州 后端实习", null, "ACTIVE");
        activeWeaknessA = seed(tenantA, "INTERVIEW_WEAKNESS", "Java 并发基础薄弱", "回答缺少细节", "ACTIVE");
        archivedA = seed(tenantA, "JOB_PREFERENCE", "杭州 已归档偏好", null, "ARCHIVED");
        activeJobB = seed(tenantB, "JOB_PREFERENCE", "杭州 后端 B 专属", null, "ACTIVE");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void recallReturnsOnlyActiveMemoriesOfCurrentTenant() {
        UserContext.set(tenantA);

        List<MemoryItem> byConcurrency = recallService.recall("并发", 10);
        assertThat(byConcurrency).extracting(MemoryItem::content).containsExactly("Java 并发基础薄弱");

        List<MemoryItem> byCity = recallService.recall("杭州 后端", 10);
        assertThat(byCity).extracting(MemoryItem::content).containsExactly("目标杭州 后端实习");
        assertThat(byCity).extracting(MemoryItem::content).doesNotContain("杭州 已归档偏好", "杭州 后端 B 专属");
    }

    @Test
    void profileAndRecallByTypeRespectTenantTypeAndStatus() {
        UserContext.set(tenantA);

        assertThat(recallService.profile(10)).extracting(MemoryItem::content)
                .containsExactly("目标杭州 后端实习");
        assertThat(recallService.recallByType("并发", MemoryType.INTERVIEW_WEAKNESS, 5))
                .extracting(MemoryItem::content).containsExactly("Java 并发基础薄弱");

        UserContext.set(tenantB);
        assertThat(recallService.profile(10)).extracting(MemoryItem::content)
                .containsExactly("杭州 后端 B 专属");
        assertThat(recallService.recall("并发", 10)).isEmpty();
    }

    @Test
    void recallDoesNotModifyUpdatedAt() {
        UserContext.set(tenantA);
        LocalDateTime before = updatedAt(activeJobA);
        LocalDateTime beforeWeakness = updatedAt(activeWeaknessA);

        recallService.recall("杭州", 10);
        recallService.profile(10);
        recallService.recallByType("并发", MemoryType.INTERVIEW_WEAKNESS, 5);

        assertThat(updatedAt(activeJobA)).isEqualTo(before);
        assertThat(updatedAt(activeWeaknessA)).isEqualTo(beforeWeakness);
        assertThat(recallService.recall("杭州", 10)).hasSize(1);
    }

    private String seed(String tenant, String type, String content, String note, String status) {
        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("INSERT INTO user_memory "
                        + "(id, user_id, type, content, source, source_draft_id, confidence, note, status, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, '面试评估', ?, 0.80, ?, ?, NOW(3), NOW(3))",
                id, tenant, type, content, UUID.randomUUID().toString(), note, status);
        return id;
    }

    private LocalDateTime updatedAt(String id) {
        return jdbcTemplate.queryForObject("SELECT updated_at FROM user_memory WHERE id = ?",
                LocalDateTime.class, id);
    }
}
