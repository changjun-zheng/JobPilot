-- I-6 · Agent 运行时升级（P0）：会话绑定 Agent + 上下文摘要
ALTER TABLE conversation
    ADD COLUMN agent_id VARCHAR(32) NOT NULL DEFAULT 'job_copilot'
        COMMENT '本会话绑定的 AgentDefinition.id；首轮写入，后续不得切换（切换请新建会话）' AFTER title,
    ADD COLUMN summary TEXT NULL
        COMMENT '较早消息的压缩摘要（ConversationSummarizer 维护，注入上下文 L3 摘要层）' AFTER agent_id,
    ADD COLUMN summarized_count INT NOT NULL DEFAULT 0
        COMMENT '摘要已覆盖的前 N 条消息（按 created_at,id 升序）；0 = 未摘要' AFTER summary;
