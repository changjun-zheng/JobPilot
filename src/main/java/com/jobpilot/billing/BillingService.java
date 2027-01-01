package com.jobpilot.billing;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 用户套餐（I-5）。当前为演示兑换码模式：不接支付渠道，用固定兑换码延长 PRO 有效期。
 * 所有 SQL 都显式带 user_id 参数，身份由调用方从 UserContext 取得。
 */
@Service
public class BillingService {

    private final JdbcTemplate jdbc;

    public BillingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record PlanView(String plan, LocalDateTime expiresAt, boolean active, List<String> features) {
    }

    public PlanView status(String userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT plan, expires_at FROM user_plan WHERE user_id = ?", userId);
        if (rows.isEmpty()) {
            return new PlanView("FREE", null, true, List.of("每日 50,000 token", "基础 Agent 工具"));
        }
        Map<String, Object> row = rows.getFirst();
        String plan = String.valueOf(row.get("plan"));
        LocalDateTime expiresAt = toDateTime(row.get("expires_at"));
        boolean expired = "PRO".equals(plan) && expiresAt != null && expiresAt.isBefore(LocalDateTime.now());
        if (expired) {
            return new PlanView("FREE", null, true, List.of("每日 50,000 token", "基础 Agent 工具"));
        }
        List<String> features = "PRO".equals(plan)
                ? List.of("更高每日配额（配置项可调）", "全部 Agent 工具", "优先支持")
                : List.of("每日 50,000 token", "基础 Agent 工具");
        return new PlanView(plan, expiresAt, true, features);
    }

    /** 演示兑换码：JOBPILOT-PRO-30 / JOBPILOT-PRO-365 */
    public PlanView redeem(String userId, String code) {
        int days = switch (code == null ? "" : code.strip().toUpperCase()) {
            case "JOBPILOT-PRO-30" -> 30;
            case "JOBPILOT-PRO-365" -> 365;
            default -> throw new ApiException(ErrorCode.BAD_REQUEST, "兑换码无效或已停止使用");
        };
        PlanView current = status(userId);
        LocalDateTime base = current.expiresAt() != null && current.expiresAt().isAfter(LocalDateTime.now())
                ? current.expiresAt() : LocalDateTime.now();
        LocalDateTime expiresAt = base.plusDays(days);
        jdbc.update("""
                INSERT INTO user_plan (user_id, plan, expires_at, updated_at)
                VALUES (?, 'PRO', ?, CURRENT_TIMESTAMP(3))
                ON DUPLICATE KEY UPDATE plan = 'PRO', expires_at = VALUES(expires_at), updated_at = CURRENT_TIMESTAMP(3)
                """, userId, Timestamp.valueOf(expiresAt));
        return status(userId);
    }

    private static LocalDateTime toDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp ts) {
            return ts.toLocalDateTime();
        }
        if (value instanceof LocalDateTime dt) {
            return dt;
        }
        return LocalDateTime.parse(value.toString().replace(' ', 'T'));
    }
}
