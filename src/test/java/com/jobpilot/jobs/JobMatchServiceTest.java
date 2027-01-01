package com.jobpilot.jobs;

import com.jobpilot.domain.JobProfileEntity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JobMatchServiceTest {

    private final JobMatchService service = new JobMatchService();

    private JobProfileEntity profile(String headline, String skills, Integer years) {
        JobProfileEntity p = new JobProfileEntity();
        p.setUserId("tenant-a");
        p.setHeadline(headline);
        p.setSkills(skills);
        p.setYearsExperience(years);
        return p;
    }

    @Test
    void splitsSkillsIntoMatchedAndMissing() {
        JobProfileEntity profile = profile("Java 后端", "Java, Spring Boot, MySQL, Redis, Docker", 2);

        JobMatchService.MatchReport report = service.match(profile, "Java 后端",
                "要求 3 年以上经验，熟悉 Java、Spring Boot、MySQL、Kafka 与 Docker，有高并发经验优先");

        assertThat(report.jobTitle()).isEqualTo("Java 后端");
        assertThat(report.requiredSkills()).contains("Java", "Spring Boot", "MySQL", "Kafka", "Docker", "高并发");
        assertThat(report.matchedSkills()).contains("Java", "Spring Boot", "MySQL", "Docker");
        assertThat(report.missingSkills()).contains("Kafka", "高并发");
        assertThat(report.requiredYears()).isEqualTo(3);
        assertThat(report.profileYears()).isEqualTo(2);
        assertThat(report.experienceVerdict()).contains("经验年限不足");
        assertThat(report.score()).isBetween(1, 99);
    }

    @Test
    void withoutYearsRequirementScoresBySkillsOnly() {
        JobProfileEntity profile = profile(null, "Java, MySQL", 2);

        JobMatchService.MatchReport report = service.match(profile, null, "熟悉 Java 与 MySQL");

        assertThat(report.jobTitle()).isNull();
        assertThat(report.requiredSkills()).containsExactly("Java", "MySQL");
        assertThat(report.missingSkills()).isEmpty();
        assertThat(report.requiredYears()).isNull();
        assertThat(report.experienceVerdict()).isEqualTo("JD 未写明经验年限要求");
        assertThat(report.score()).isEqualTo(100);
    }

    @Test
    void enoughExperienceScoresFullOnExperiencePart() {
        JobProfileEntity profile = profile(null, "Java", 5);

        JobMatchService.MatchReport report = service.match(profile, "后端", "3 年以上工作经验，熟悉 Java");

        assertThat(report.experienceVerdict()).contains("满足经验要求");
        // 技能 100 分 * 0.7 + 经验 100 分 * 0.3
        assertThat(report.score()).isEqualTo(100);
    }

    @Test
    void jdWithoutKnownKeywordsScoresZeroWhenNoYears() {
        JobMatchService.MatchReport report = service.match(profile(null, "Java", null), null, "热爱技术，沟通良好");

        assertThat(report.requiredSkills()).isEmpty();
        assertThat(report.score()).isEqualTo(0);
    }

    @Test
    void profileIsUsableOnlyWhenAtLeastOneTextFieldIsFilled() {
        assertThat(service.hasUsableProfile(new JobProfileEntity())).isFalse();
        assertThat(service.hasUsableProfile(null)).isFalse();

        JobProfileEntity onlyYears = new JobProfileEntity();
        onlyYears.setYearsExperience(3);
        assertThat(service.hasUsableProfile(onlyYears)).isFalse();

        JobProfileEntity withHeadline = new JobProfileEntity();
        withHeadline.setHeadline("Java 后端");
        assertThat(service.hasUsableProfile(withHeadline)).isTrue();
    }
}
