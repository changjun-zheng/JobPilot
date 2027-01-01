package com.jobpilot.controller;

import com.jobpilot.agent.definition.AgentRegistry;
import com.jobpilot.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Agent 目录接口（P0-a）：{@code GET /api/v1/agents}。
 * <p>只暴露 id、展示名、描述与工具名，不返回 systemPrompt 原文。</p>
 */
@RestController
@RequestMapping("/api/v1/agents")
public class AgentCatalogController {

    private final AgentRegistry agentRegistry;

    public AgentCatalogController(AgentRegistry agentRegistry) {
        this.agentRegistry = agentRegistry;
    }

    @GetMapping
    public ApiResponse<List<AgentController.AgentView>> list() {
        return ApiResponse.ok(agentRegistry.list().stream()
                .map(AgentController.AgentView::from)
                .toList());
    }
}
