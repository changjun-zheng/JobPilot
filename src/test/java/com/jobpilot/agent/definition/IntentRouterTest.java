package com.jobpilot.agent.definition;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IntentRouterTest {

    private final IntentRouter router = new IntentRouter(new IntentRoutingProperties());

    @Test
    void ordinaryMessagesFallBackToJobCopilot() {
        for (String message : new String[]{"你好", "继续", "问题", "找杭州后端实习", "帮我查一下投递记录"}) {
            IntentRouter.Decision decision = router.route(message);
            assertThat(decision.agentId()).as(message).isEqualTo("job_copilot");
            assertThat(decision.intent()).as(message).isEqualTo("job_copilot");
            assertThat(decision.score()).as(message).isZero();
            assertThat(decision.rule()).as(message).isEqualTo("default");
            assertThat(decision.routedToSpecialist()).isFalse();
        }
    }

    @Test
    void nullAndBlankMessagesReturnDefaultWithoutThrowing() {
        assertThat(router.route(null).agentId()).isEqualTo("job_copilot");
        assertThat(router.route("   ").rule()).isEqualTo("default");
    }

    @Test
    void memoryCuratorKeywordRoutesWithExplainableRule() {
        IntentRouter.Decision decision = router.route("帮我整理记忆");

        assertThat(decision.agentId()).isEqualTo("memory_curator");
        assertThat(decision.intent()).isEqualTo("memory_curator");
        assertThat(decision.score()).isEqualTo(3);
        assertThat(decision.rule()).isEqualTo("memory-curator-keyword");
        assertThat(decision.routedToSpecialist()).isTrue();
    }

    @Test
    void rememberPreferenceRoutesToMemoryCurator() {
        IntentRouter.Decision decision = router.route("记住我的偏好：以后只看杭州后端岗位");

        assertThat(decision.agentId()).isEqualTo("memory_curator");
        assertThat(decision.score()).isEqualTo(2);
        assertThat(decision.rule()).isEqualTo("memory-remember-preference");
    }

    @Test
    void organizePreferenceAndReviewExpressionRouteToMemoryCurator() {
        assertThat(router.route("帮我整理一下我的偏好和弱点").agentId()).isEqualTo("memory_curator");
        assertThat(router.route("帮我整理一下我的偏好和弱点").rule()).isEqualTo("memory-organize-preference");

        IntentRouter.Decision review = router.route("复盘一下我的表达问题");
        assertThat(review.agentId()).isEqualTo("memory_curator");
        assertThat(review.rule()).isEqualTo("memory-review-expression");
    }

    @Test
    void mockInterviewRoutesToInterviewer() {
        IntentRouter.Decision decision = router.route("开始模拟面试");

        assertThat(decision.agentId()).isEqualTo("interviewer");
        assertThat(decision.score()).isEqualTo(3);
        assertThat(decision.rule()).isEqualTo("mock-interview");
        assertThat(decision.routedToSpecialist()).isTrue();
    }

    @Test
    void interviewerPersonaAndQuestionRoutesToInterviewer() {
        IntentRouter.Decision persona = router.route("扮演面试官问我问题");
        assertThat(persona.agentId()).isEqualTo("interviewer");
        assertThat(persona.score()).isEqualTo(2);
        assertThat(persona.rule()).isEqualTo("interviewer-persona");

        IntentRouter.Decision question = router.route("来一道算法题");
        assertThat(question.agentId()).isEqualTo("interviewer");
        assertThat(question.score()).isEqualTo(2);
        assertThat(question.rule()).isEqualTo("interview-question");
    }

    @Test
    void tiedSpecialistScoresFallBackAsAmbiguous() {
        IntentRouter.Decision decision = router.route("开始模拟面试并整理记忆");

        assertThat(decision.agentId()).isEqualTo("job_copilot");
        assertThat(decision.score()).isZero();
        assertThat(decision.rule()).isEqualTo("ambiguous");
    }

    @Test
    void higherScoreWinsWhenMarginIsSatisfied() {
        IntentRouter.Decision decision = router.route("记住我的偏好，然后开始模拟面试");

        assertThat(decision.agentId()).isEqualTo("interviewer");
        assertThat(decision.rule()).isEqualTo("mock-interview");
    }

    @Test
    void configurableMarginTurnsNearTieIntoAmbiguous() {
        IntentRoutingProperties props = new IntentRoutingProperties();
        props.setMinMargin(2);
        IntentRouter strict = new IntentRouter(props);

        assertThat(strict.route("记住我的偏好，然后开始模拟面试").rule()).isEqualTo("ambiguous");
    }

    @Test
    void belowThresholdFallsBack() {
        IntentRoutingProperties props = new IntentRoutingProperties();
        props.setMinScore(4);
        IntentRouter strict = new IntentRouter(props);

        IntentRouter.Decision decision = strict.route("记住我的偏好");
        assertThat(decision.agentId()).isEqualTo("job_copilot");
        assertThat(decision.rule()).isEqualTo("below-threshold");
    }

    @Test
    void disabledRouterAlwaysFallsBack() {
        IntentRoutingProperties props = new IntentRoutingProperties();
        props.setEnabled(false);
        IntentRouter disabled = new IntentRouter(props);

        assertThat(disabled.route("开始模拟面试").agentId()).isEqualTo("job_copilot");
        assertThat(disabled.route("开始模拟面试").rule()).isEqualTo("default");
    }
}
