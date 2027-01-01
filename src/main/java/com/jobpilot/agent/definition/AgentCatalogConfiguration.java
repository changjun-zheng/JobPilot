package com.jobpilot.agent.definition;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 三个内置 Agent 定义的 Spring 装配处（P0-a）。
 * <p>
 * 用 {@code @Bean} 声明而不是从 yml 读取：提示词与工具白名单是行为契约，放配置里既难维护
 * 又失去编译期检查；{@code AgentRegistry} 会在启动时校验 id 与工具引用。
 */
@Configuration
public class AgentCatalogConfiguration {

    @Bean
    public AgentDefinition jobCopilotDefinition() {
        return new AgentDefinition(
                "job_copilot",
                "求职助手",
                "求职全流程默认助手：检索证据、分析 JD、管理投递、整理长期记忆。",
                AgentPrompts.JOB_COPILOT,
                AgentPrompts.JOB_COPILOT_TOOLS,
                true,
                null,
                null
        );
    }

    @Bean
    public AgentDefinition memoryCuratorDefinition() {
        return new AgentDefinition(
                "memory_curator",
                "记忆整理师",
                "只把值得长期记住的事实整理成待审批候选记忆，不直接写入。",
                AgentPrompts.MEMORY_CURATOR,
                AgentPrompts.MEMORY_CURATOR_TOOLS,
                false,
                3,
                3
        );
    }

    @Bean
    public AgentDefinition interviewerDefinition() {
        return new AgentDefinition(
                "interviewer",
                "模拟面试官",
                "模拟面试人格定义；面试阶段推进由服务端状态机裁决，不经 ReAct 循环执行工具。",
                AgentPrompts.INTERVIEWER,
                AgentPrompts.INTERVIEWER_TOOLS,
                true,
                null,
                null
        );
    }
}
