package com.jobpilot.agent.guard;

/** 限流 key 的场景前缀：同一用户在不同入口共享不同的分钟窗口配额。 */
public enum GuardScene {
    AGENT_CHAT,
    INTERVIEW
}
