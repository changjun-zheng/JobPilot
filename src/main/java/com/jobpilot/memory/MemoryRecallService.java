package com.jobpilot.memory;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.jobpilot.agent.context.MemoryItem;
import com.jobpilot.domain.MemoryStatus;
import com.jobpilot.domain.MemoryType;
import com.jobpilot.domain.UserMemoryEntity;
import com.jobpilot.mapper.UserMemoryMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 长期记忆召回（P0-c）：让审批通过的记忆第一次被读进模型上下文。
 *
 * <h3>为什么方法不收 userId</h3>
 * 与 {@link MemoryService} 一致：{@code user_memory} 是租户表，{@code TenantLineInnerInterceptor}
 * 自动从 {@code UserContext} 注入 {@code user_id}；调用方必须保证线程上下文就位。
 *
 * <h3>为什么不用 LLM / embedding</h3>
 * 召回必须便宜、确定、可测：纯本地关键词重合（汉字 2 字滑窗 + 拉丁词 ≥3）足够把短小的偏好/弱点
 * 捞回来；语义召回留给 RAG，不在记忆表上再叠一套向量索引。
 */
@Service
public class MemoryRecallService {

    private static final int DEFAULT_LIMIT = 5;
    private static final int MAX_LIMIT = 200;
    private static final int CANDIDATE_LIMIT = 200;
    private static final Pattern LATIN_WORD = Pattern.compile("[a-z0-9]{3,}");
    private static final List<MemoryType> PROFILE_TYPES =
            List.of(MemoryType.JOB_PREFERENCE, MemoryType.EXPRESSION_ISSUE);

    private final UserMemoryMapper memoryMapper;

    public MemoryRecallService(UserMemoryMapper memoryMapper) {
        this.memoryMapper = memoryMapper;
    }

    /**
     * 稳定画像：ACTIVE 且类型 ∈ {JOB_PREFERENCE, EXPRESSION_ISSUE}；
     * 排序：类型固定序（JOB_PREFERENCE 在前）→ created_at 升序 → id 升序（追加式，前缀稳定）。
     */
    public List<MemoryItem> profile(int limit) {
        int max = clampLimit(limit);
        QueryWrapper<UserMemoryEntity> wrapper = new QueryWrapper<>();
        wrapper.eq("status", MemoryStatus.ACTIVE.name())
                .in("type", PROFILE_TYPES.stream().map(Enum::name).toList())
                .last("LIMIT " + CANDIDATE_LIMIT);
        List<UserMemoryEntity> rows = memoryMapper.selectList(wrapper);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<UserMemoryEntity> filtered = new ArrayList<>();
        for (UserMemoryEntity row : rows) {
            if (row != null && isActive(row) && profileRank(row.getType()) >= 0) {
                filtered.add(row);
            }
        }
        filtered.sort(Comparator
                .comparingInt((UserMemoryEntity row) -> profileRank(row.getType()))
                .thenComparing(UserMemoryEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(UserMemoryEntity::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        return filtered.stream().limit(max).map(this::toItem).toList();
    }

    /** 查询相关召回：ACTIVE 全部类型中按关键词重合打分；score>=1 才返回；同分按 updated_at 降序、id 升序。 */
    public List<MemoryItem> recall(String query, int limit) {
        return recallInternal(query, null, limit);
    }

    /** 按类型收窄：面试官召回 INTERVIEW_WEAKNESS（query = 公司 + 岗位），不看偏好类。 */
    public List<MemoryItem> recallByType(String query, MemoryType type, int limit) {
        if (type == null) {
            return List.of();
        }
        return recallInternal(query, type, limit);
    }

    private List<MemoryItem> recallInternal(String query, MemoryType type, int limit) {
        Set<String> tokens = tokenize(query);
        if (tokens.isEmpty()) {
            return List.of();
        }
        QueryWrapper<UserMemoryEntity> wrapper = new QueryWrapper<>();
        wrapper.eq("status", MemoryStatus.ACTIVE.name());
        if (type != null) {
            wrapper.eq("type", type.name());
        }
        wrapper.orderByDesc("updated_at").last("LIMIT " + CANDIDATE_LIMIT);
        List<UserMemoryEntity> rows = memoryMapper.selectList(wrapper);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<ScoredMemory> scored = new ArrayList<>();
        for (UserMemoryEntity row : rows) {
            if (row == null || !isActive(row)) {
                continue;
            }
            if (type != null && !type.name().equals(row.getType())) {
                continue;
            }
            int score = score(row, tokens);
            if (score >= 1) {
                scored.add(new ScoredMemory(row, score));
            }
        }
        scored.sort(Comparator
                .comparingInt(ScoredMemory::score).reversed()
                .thenComparing((ScoredMemory item) -> item.memory().getUpdatedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(item -> item.memory().getId(),
                        Comparator.nullsLast(Comparator.naturalOrder())));
        int max = clampLimit(limit);
        return scored.stream().limit(max).map(item -> toItem(item.memory())).toList();
    }

    private int score(UserMemoryEntity row, Set<String> tokens) {
        String haystack = ((row.getContent() == null ? "" : row.getContent()) + " "
                + (row.getNote() == null ? "" : row.getNote())).toLowerCase(Locale.ROOT);
        int score = 0;
        for (String token : tokens) {
            if (haystack.contains(token)) {
                score++;
            }
        }
        return score;
    }

    private Set<String> tokenize(String query) {
        if (query == null || query.isBlank()) {
            return Set.of();
        }
        String lower = query.toLowerCase(Locale.ROOT);
        Set<String> tokens = new LinkedHashSet<>();
        // 拉丁词 ≥3 字符
        Matcher matcher = LATIN_WORD.matcher(lower);
        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        // 连续汉字滑窗：2 字一片（单字片段无意义，忽略）
        StringBuilder hanRun = new StringBuilder();
        for (int i = 0; i < lower.length(); ) {
            int cp = lower.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) {
                hanRun.appendCodePoint(cp);
            } else {
                addHanBigrams(hanRun.toString(), tokens);
                hanRun.setLength(0);
            }
        }
        addHanBigrams(hanRun.toString(), tokens);
        return tokens;
    }

    private void addHanBigrams(String run, Set<String> tokens) {
        int[] codePoints = run.codePoints().toArray();
        if (codePoints.length < 2) {
            return;
        }
        for (int i = 0; i + 1 < codePoints.length; i++) {
            tokens.add(new String(codePoints, i, 2));
        }
    }

    private boolean isActive(UserMemoryEntity row) {
        return MemoryStatus.ACTIVE.name().equals(row.getStatus());
    }

    private int profileRank(String type) {
        if (MemoryType.JOB_PREFERENCE.name().equals(type)) {
            return 0;
        }
        if (MemoryType.EXPRESSION_ISSUE.name().equals(type)) {
            return 1;
        }
        return -1;
    }

    private MemoryItem toItem(UserMemoryEntity row) {
        return new MemoryItem(row.getType(), row.getContent(), row.getNote());
    }

    private int clampLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private record ScoredMemory(UserMemoryEntity memory, int score) {
    }
}
