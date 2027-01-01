-- I-5 订阅/计费：每租户一条当前套餐记录（演示兑换码模式，无真实支付）
CREATE TABLE IF NOT EXISTS user_plan (
    user_id VARCHAR(64) NOT NULL PRIMARY KEY,
    plan VARCHAR(16) NOT NULL DEFAULT 'FREE',
    expires_at DATETIME(3) NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);
