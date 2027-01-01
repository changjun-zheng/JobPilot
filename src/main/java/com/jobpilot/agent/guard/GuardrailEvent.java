package com.jobpilot.agent.guard;

/**
 * 护栏事件（P0-d）：只记录规则名与不含原文/密钥的安全详情。
 */
public record GuardrailEvent(String rule, String detail) {
}
