package com.jobpilot.memory;

import com.jobpilot.agent.context.MemoryItem;
import com.jobpilot.domain.MemoryStatus;
import com.jobpilot.domain.MemoryType;
import com.jobpilot.domain.UserMemoryEntity;
import com.jobpilot.mapper.UserMemoryMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MemoryRecallServiceTest {

    private final UserMemoryMapper memoryMapper = mock(UserMemoryMapper.class);
    private final MemoryRecallService service = new MemoryRecallService(memoryMapper);

    @Test
    void recallScoresKeywordMatchesAndOrdersByScoreThenUpdatedAtThenId() {
        when(memoryMapper.selectList(any())).thenReturn(List.of(
                row("b", MemoryType.JOB_PREFERENCE, "后端 实习", null, MemoryStatus.ACTIVE,
                        t(2026, 1, 3)),
                row("a", MemoryType.JOB_PREFERENCE, "JAVA 后端开发", null, MemoryStatus.ACTIVE,
                        t(2026, 1, 1)),
                row("c", MemoryType.EXPRESSION_ISSUE, "表达问题", "后端 表达偏长", MemoryStatus.ACTIVE,
                        t(2026, 1, 3))));

        List<MemoryItem> result = service.recall("Java 后端", 10);

        // a 命中两个词（score=2）排最前；b/c 同分按 updated_at 降序后 id 升序；note 也参与打分
        assertThat(result).extracting(MemoryItem::content)
                .containsExactly("JAVA 后端开发", "后端 实习", "表达问题");
    }

    @Test
    void blankSymbolOrUnmatchedQueryReturnsEmptyWithoutQuerying() {
        assertThat(service.recall(null, 5)).isEmpty();
        assertThat(service.recall("   ", 5)).isEmpty();
        assertThat(service.recall("?!，。", 5)).isEmpty();
        verifyNoInteractions(memoryMapper);

        when(memoryMapper.selectList(any())).thenReturn(List.of(
                row("a", MemoryType.JOB_PREFERENCE, "目标杭州", null, MemoryStatus.ACTIVE, t(2026, 1, 1))));
        assertThat(service.recall("深圳", 5)).isEmpty();
    }

    @Test
    void limitIsClampedToDefaultAndUpperBound() {
        List<UserMemoryEntity> many = new ArrayList<>();
        for (int i = 0; i < 210; i++) {
            many.add(row(String.format("id-%03d", i), MemoryType.JOB_PREFERENCE, "后端 偏好" + i, null,
                    MemoryStatus.ACTIVE, t(2026, 1, 1).plusMinutes(i)));
        }
        when(memoryMapper.selectList(any())).thenReturn(many);

        assertThat(service.recall("后端", 3)).hasSize(3);
        assertThat(service.recall("后端", 0)).hasSize(5);
        assertThat(service.recall("后端", -1)).hasSize(5);
        assertThat(service.recall("后端", 999)).hasSize(200);
    }

    @Test
    void profileOnlyIncludesTwoTypesInStableAppendOrder() {
        when(memoryMapper.selectList(any())).thenReturn(List.of(
                row("w", MemoryType.INTERVIEW_WEAKNESS, "弱点", null, MemoryStatus.ACTIVE, t(2026, 1, 1)),
                row("e1", MemoryType.EXPRESSION_ISSUE, "表达一", null, MemoryStatus.ACTIVE, t(2026, 1, 1)),
                row("p2", MemoryType.JOB_PREFERENCE, "偏好二", null, MemoryStatus.ACTIVE, t(2026, 1, 2)),
                row("p1", MemoryType.JOB_PREFERENCE, "偏好一", null, MemoryStatus.ACTIVE, t(2026, 1, 1)),
                row("p3", MemoryType.JOB_PREFERENCE, "已归档", null, MemoryStatus.ARCHIVED, t(2026, 1, 1)),
                row("e2", MemoryType.EXPRESSION_ISSUE, "表达二", null, MemoryStatus.ACTIVE, t(2026, 1, 2))));

        List<MemoryItem> result = service.profile(10);

        // 类型固定序 JOB_PREFERENCE 在前，同类型 created_at 升序、id 升序
        assertThat(result).extracting(MemoryItem::content)
                .containsExactly("偏好一", "偏好二", "表达一", "表达二");
        assertThat(service.profile(3)).hasSize(3);
        assertThat(service.profile(0)).hasSize(4);
    }

    @Test
    void recallByTypeOnlyReturnsRequestedType() {
        when(memoryMapper.selectList(any())).thenReturn(List.of(
                row("w", MemoryType.INTERVIEW_WEAKNESS, "Java 并发薄弱", null, MemoryStatus.ACTIVE, t(2026, 1, 2)),
                row("p", MemoryType.JOB_PREFERENCE, "Java 后端偏好", null, MemoryStatus.ACTIVE, t(2026, 1, 1))));

        assertThat(service.recallByType("Java", MemoryType.INTERVIEW_WEAKNESS, 5))
                .extracting(MemoryItem::content).containsExactly("Java 并发薄弱");
        assertThat(service.recallByType("Java", null, 5)).isEmpty();
    }

    private static LocalDateTime t(int year, int month, int day) {
        return LocalDateTime.of(year, month, day, 10, 0);
    }

    private static UserMemoryEntity row(String id, MemoryType type, String content, String note,
                                        MemoryStatus status, LocalDateTime updatedAt) {
        UserMemoryEntity entity = new UserMemoryEntity();
        entity.setId(id);
        entity.setUserId("tenant-a");
        entity.setType(type.name());
        entity.setContent(content);
        entity.setNote(note);
        entity.setStatus(status.name());
        entity.setCreatedAt(updatedAt);
        entity.setUpdatedAt(updatedAt);
        return entity;
    }
}
