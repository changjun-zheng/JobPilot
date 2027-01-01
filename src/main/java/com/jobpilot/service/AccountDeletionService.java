package com.jobpilot.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 账号注销（BRD 数据可携带 / 删除权 · I-5 合规收口）：把当前租户在**所有租户表**里的行
 * 连同账号与凭证一并物理删除。
 * <p>
 * 为什么用 JdbcTemplate 而不是逐个 Mapper：
 * <ol>
 *   <li>要删的就是「这个租户的全部行」，条件本就只有 {@code user_id = ?}——显式写参数比依赖
 *       拦截器注入更直白、也更容易审计；</li>
 *   <li>认证表（{@code user_account} / {@code user_credential}）在 {@code TENANT_EXEMPT_TABLES} 里，
 *       拦截器不会给它们注入条件，必须自己带过滤——统一走「显式带 userId」一个写法，不会漏。</li>
 * </ol>
 * <p>
 * 平台内容（{@code platform_*} 与 {@code kb_document} / {@code kb_chunk} 的 {@code owner='PLATFORM'} 行）
 * 不属于任何租户，不删：{@code WHERE user_id = ?} 天然碰不到 {@code user_id IS NULL} 的平台行。
 * <p>
 * <b>新增业务表时必须同步补进 {@link #TENANT_TABLES}</b>，否则注销后该表会留下孤儿行。
 * 集成测试 {@code AccountDeletionIntegrationTest} 会用 {@code information_schema} 校验
 * 「库里每张带 user_id 的租户表都在清单里」——漏加会直接测试失败。
 */
@Service
public class AccountDeletionService {

    /** 租户表（都有 user_id 列；按「子表 → 父表」顺序删，即便将来加外键也不至于撞约束） */
    static final List<String> TENANT_TABLES = List.of(
            "kb_chunk", "kb_document",
            "interview_message", "interview_session_company", "interview_session",
            "agent_trace_step", "agent_trace", "agent_approval_draft",
            "conversation_message", "conversation",
            "job_application", "user_memory", "usage_record", "job_profile", "user_plan");

    private final JdbcTemplate jdbcTemplate;

    public AccountDeletionService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 注销结果：总删除行数 + 每张表删了多少（便于排障与测试断言） */
    public record DeletionResult(String userId, int totalRows, Map<String, Integer> deletedByTable) {
    }

    @Transactional
    public DeletionResult deleteAccount(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        Map<String, Integer> byTable = new LinkedHashMap<>();
        int total = 0;
        for (String table : TENANT_TABLES) {
            int deleted = jdbcTemplate.update("DELETE FROM " + table + " WHERE user_id = ?", userId);
            byTable.put(table, deleted);
            total += deleted;
        }
        // 凭证与账号本体（user_account.id 就是 userId，没有单独的用户列）
        int credentials = jdbcTemplate.update("DELETE FROM user_credential WHERE user_id = ?", userId);
        byTable.put("user_credential", credentials);
        int accounts = jdbcTemplate.update("DELETE FROM user_account WHERE id = ?", userId);
        byTable.put("user_account", accounts);
        total += credentials + accounts;
        return new DeletionResult(userId, total, byTable);
    }
}
