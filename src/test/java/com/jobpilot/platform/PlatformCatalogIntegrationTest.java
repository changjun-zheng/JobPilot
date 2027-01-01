package com.jobpilot.platform;

import com.jobpilot.domain.PlatformCompanyEntity;
import com.jobpilot.support.MySqlIntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 平台公司/岗位目录的只读查询。种子由 {@code V11__platform_corpus.sql} 写入——
 * 平台表**无租户**、所有用户可读。
 */
@SpringBootTest
@ActiveProfiles("local")
@ContextConfiguration(classes = com.jobpilot.agent.AgentChatServiceIntegrationTest.TestPorts.class)
@Transactional
class PlatformCatalogIntegrationTest extends MySqlIntegrationTestBase {

    @Autowired
    private PlatformCatalogService catalogService;

    @Test
    void listsAllPositions() {
        assertThat(catalogService.positions()).extracting(p -> p.getName())
                .contains("后端开发", "算法工程师", "前端开发");
    }

    @Test
    void findsCompaniesThatHireAGivenPosition() {
        // 「按岗位反查公司」——你描述的筛选入口
        assertThat(catalogService.companies("后端开发", null))
                .extracting(PlatformCompanyEntity::getName)
                .contains("字节跳动", "美团", "小米")
                .doesNotContain("某 AI 初创"); // 它只招算法
    }

    @Test
    void findsCompaniesByKeyword() {
        assertThat(catalogService.companies(null, "字节"))
                .extracting(PlatformCompanyEntity::getName).containsExactly("字节跳动");
    }

    @Test
    void unknownPositionYieldsEmpty() {
        assertThat(catalogService.companies("不存在的岗位", null)).isEmpty();
    }

    @Test
    void activeCompaniesByIdsReturnsOnlyRequestedActiveOnes() {
        // 命中数 == 去重后的请求数 才说明请求的 ID 都有效——调用方据此拒绝「无效/已下架」
        assertThat(catalogService.activeCompaniesByIds(List.of("comp-bytedance", "no-such-id")))
                .extracting(PlatformCompanyEntity::getId)
                .containsExactly("comp-bytedance");
    }

    // ── 职位（带 JD）────────────────────────────────────────────

    @Test
    void seededJobsAreListedWithCompanyInfoAndSingleLineExcerpt() {
        var jobs = catalogService.jobs(null, null, null, 0);
        assertThat(jobs).extracting(PlatformCatalogService.JobSummary::id)
                .contains("job-bytedance-java-backend", "job-meituan-backend",
                        "job-xiaomi-frontend", "job-startup-algo");

        var byId = jobs.stream().collect(java.util.stream.Collectors.toMap(
                PlatformCatalogService.JobSummary::id, j -> j));
        var bytedance = byId.get("job-bytedance-java-backend");
        assertThat(bytedance.companyName()).isEqualTo("字节跳动");
        assertThat(bytedance.companyTier()).isEqualTo("BIG_TECH");
        assertThat(bytedance.title()).isEqualTo("Java 后端开发");
        // 摘要压成单行、不带 JD 原文的换行
        assertThat(bytedance.excerpt()).doesNotContain("\n").isNotBlank();
    }

    @Test
    void jobsFilterByKeywordPositionCompanyAndLimit() {
        // 关键词命中公司名（字节 → 字节跳动的职位）
        assertThat(catalogService.jobs("字节", null, null, 0))
                .extracting(PlatformCatalogService.JobSummary::id)
                .contains("job-bytedance-java-backend")
                .doesNotContain("job-meituan-backend");
        // 关键词命中职位名（前端）
        assertThat(catalogService.jobs("前端", null, null, 0))
                .extracting(PlatformCatalogService.JobSummary::id)
                .contains("job-xiaomi-frontend")
                .doesNotContain("job-bytedance-java-backend");
        // 岗位字典名「后端开发」：职位名包含它的两条在校招种子范围内
        assertThat(catalogService.jobs(null, "后端开发", null, 0))
                .extracting(PlatformCatalogService.JobSummary::id)
                .contains("job-bytedance-java-backend", "job-meituan-backend")
                .doesNotContain("job-xiaomi-frontend", "job-startup-algo");
        // 公司过滤：不存在的公司返回空而不是全量
        assertThat(catalogService.jobs(null, null, "comp-xiaomi", 0))
                .extracting(PlatformCatalogService.JobSummary::id).containsExactly("job-xiaomi-frontend");
        assertThat(catalogService.jobs(null, null, "no-such-company", 0)).isEmpty();
        // limit 生效
        assertThat(catalogService.jobs(null, null, null, 2)).hasSize(2);
    }

    @Test
    void jobDetailCarriesFullDescriptionAndUnknownIdIs404() {
        var detail = catalogService.job("job-meituan-backend");
        assertThat(detail.companyName()).isEqualTo("美团");
        assertThat(detail.title()).contains("后端开发");
        assertThat(detail.jobDescription()).contains("MySQL", "Redis");

        assertThatThrownBy(() -> catalogService.job("no-such-job"))
                .isInstanceOf(com.jobpilot.common.ApiException.class)
                .hasMessageContaining("职位不存在");
    }
}
