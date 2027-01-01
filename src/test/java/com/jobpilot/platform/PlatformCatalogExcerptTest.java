package com.jobpilot.platform;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 职位列表摘要（纯函数，不需要 Spring / MySQL） */
class PlatformCatalogExcerptTest {

    @Test
    void collapsesWhitespaceIntoOneLine() {
        assertThat(PlatformCatalogService.excerpt("  岗位职责：\n1. Java\n\n2. MySQL  "))
                .isEqualTo("岗位职责： 1. Java 2. MySQL");
    }

    @Test
    void truncatesLongTextWithEllipsis() {
        String excerpt = PlatformCatalogService.excerpt("a".repeat(200));
        assertThat(excerpt).hasSize(PlatformCatalogService.EXCERPT_LENGTH + 1).endsWith("…");
    }

    @Test
    void keepsTextAtExactLimitAndHandlesNull() {
        String exact = "b".repeat(PlatformCatalogService.EXCERPT_LENGTH);
        assertThat(PlatformCatalogService.excerpt(exact)).isEqualTo(exact);
        assertThat(PlatformCatalogService.excerpt(null)).isEmpty();
    }
}
