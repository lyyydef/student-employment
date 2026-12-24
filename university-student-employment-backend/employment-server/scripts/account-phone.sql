-- Existing databases may apply this script without re-running schema.sql or data.sql.
CREATE TABLE IF NOT EXISTS account_phone (
    user_id BIGINT      NOT NULL COMMENT '已验证手机号所属账号',
    phone   VARCHAR(11) NOT NULL COMMENT '中国大陆手机号',
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_account_phone (phone),
    CONSTRAINT fk_account_phone_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='账号登录手机号';
