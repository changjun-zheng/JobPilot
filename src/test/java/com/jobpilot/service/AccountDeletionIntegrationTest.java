package com.jobpilot.service;

import com.jobpilot.application.ApplicationService;
import com.jobpilot.billing.BillingService;
import com.jobpilot.conversation.ConversationService;
import com.jobpilot.profile.JobProfileService;
import com.jobpilot.security.UserContext;
import com.jobpilot.support.MySqlIntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 账号注销（真实 MySQL）：删干净「这个租户的全部行」，不碰别人，也不碰平台数据。
 * <p>
 * 第二个用例拿 {@code information_schema} 反查：库里**每张带 user_id 的租户表**都必须在
 * {@link AccountDeletionService#TENANT_TABLES} 里——以后新增业务表忘了补清单，这里会直接红。
 */
@SpringBootTest
@ActiveProfiles("local")
@ContextConfiguration(classes = com.jobpilot.agent.AgentChatServiceIntegrationTest.TestPorts.class)
class AccountDeletionIntegrationTest extends MySqlIntegrationTestBase {

    @Autowired
    private AccountService accountService;
    @Autowired
    private AccountDeletionService deletionService;
    @Autowired
    private ApplicationService applicationService;
    @Autowired
    private ConversationService conversationService;
    @Autowired
    private JobProfileService profileService;
    @Autowired
    private BillingService billingService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private String newEmail(String tag) {
        return "del-" + tag + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    private String userIdOf(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT user_id FROM user_credential WHERE provider = 'EMAIL' AND identifier = ?",
                String.class, email);
    }

    @Test
    void deletesAllTenantDataLeavesOtherTenantAndPlatformDataAlone() {
        String victimEmail = newEmail("victim");
        String otherEmail = newEmail("other");
        accountService.register(victimEmail, "Test12345!", "v1");
        accountService.register(otherEmail, "Test12345!", "v1");
        String victimId = userIdOf(victimEmail);
        String otherId = userIdOf(otherEmail);

        // 给被注销用户铺几类数据：投递、会话、画像、套餐
        UserContext.set(victimId);
        applicationService.create(new ApplicationService.CreateCommand(
                victimId, "字节跳动", "Java 后端", "WISHLIST", null, null, null, "备注"));
        conversationService.create(victimId, "你好");
        profileService.save(victimId, new JobProfileService.Command(
                "求职中", "后端开发", "重庆", "Java, MySQL", 1, "本科", null, null));
        billingService.redeem(victimId, "JOBPILOT-PRO-30");

        // 另一个租户也有一条投递，注销后必须原封不动
        UserContext.set(otherId);
        applicationService.create(new ApplicationService.CreateCommand(
                otherId, "美团", "后端开发", "WISHLIST", null, null, null, null));
        UserContext.clear();

        // 校验密码：对、错、不存在的用户
        assertThat(accountService.verifyPassword(victimId, "Test12345!")).isTrue();
        assertThat(accountService.verifyPassword(victimId, "wrong-pass")).isFalse();
        assertThat(accountService.verifyPassword("no-such-user", "Test12345!")).isFalse();

        var result = deletionService.deleteAccount(victimId);

        assertThat(result.totalRows()).isGreaterThan(0);
        assertThat(result.deletedByTable().get("user_account")).isEqualTo(1);
        assertThat(result.deletedByTable().get("user_credential")).isEqualTo(1);
        assertThat(result.deletedByTable().get("job_application")).isEqualTo(1);
        assertThat(result.deletedByTable().get("conversation")).isEqualTo(1);
        assertThat(result.deletedByTable().get("job_profile")).isEqualTo(1);
        assertThat(result.deletedByTable().get("user_plan")).isEqualTo(1);

        // 该租户在所有租户表里一行不剩
        for (String table : AccountDeletionService.TENANT_TABLES) {
            Integer remaining = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM " + table + " WHERE user_id = ?", Integer.class, victimId);
            assertThat(remaining).as("table %s 仍有残行", table).isZero();
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_credential WHERE user_id = ?", Integer.class, victimId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_account WHERE id = ?", Integer.class, victimId)).isZero();

        // 其他租户不受影响
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE user_id = ?", Integer.class, otherId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_credential WHERE user_id = ?", Integer.class, otherId)).isEqualTo(1);
        // 平台内容（无租户）不受影响
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM platform_company WHERE status = 'ACTIVE'", Integer.class)).isPositive();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM platform_job WHERE status = 'ACTIVE'", Integer.class)).isPositive();

        // 注销后该邮箱不能再登录
        assertThatThrownBy(() -> accountService.login(victimEmail, "Test12345!"))
                .isInstanceOf(com.jobpilot.common.ApiException.class);
    }

    @Test
    void everyTenantScopedTableWithUserIdIsCoveredByTheDeletionList() {
        List<String> tablesWithUserId = jdbcTemplate.queryForList("""
                SELECT c.table_name
                FROM information_schema.columns c
                JOIN information_schema.tables t
                  ON t.table_schema = c.table_schema AND t.table_name = c.table_name
                WHERE c.table_schema = DATABASE()
                  AND t.table_type = 'BASE TABLE'
                  AND c.column_name = 'user_id'
                ORDER BY c.table_name
                """, String.class);

        List<String> covered = new ArrayList<>(AccountDeletionService.TENANT_TABLES);
        covered.add("user_credential"); // 认证表单删，但同样按 user_id 清理

        assertThat(tablesWithUserId).isNotEmpty();
        for (String table : tablesWithUserId) {
            assertThat(covered)
                    .as("租户表 %s 带 user_id 但不在 AccountDeletionService.TENANT_TABLES 里——注销会留孤儿行", table)
                    .contains(table);
        }
    }
}
