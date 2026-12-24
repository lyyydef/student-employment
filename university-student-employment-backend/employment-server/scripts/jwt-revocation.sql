-- 持久化 JWT 撤销记录。可对已有数据库重复执行。
CREATE TABLE IF NOT EXISTS jwt_revocation (
    revocation_key CHAR(64) NOT NULL,
    expires_at BIGINT NOT NULL,
    PRIMARY KEY (revocation_key),
    KEY idx_jwt_revocation_expiry (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
