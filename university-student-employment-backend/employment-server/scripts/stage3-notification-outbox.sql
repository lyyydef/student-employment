-- 可重复运行。现有站内通知保留原样。

-- 第三阶段：待发送事件与送达凭证共用一条记录。
CREATE TABLE IF NOT EXISTS notification_outbox (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    content VARCHAR(500) NOT NULL,
    status VARCHAR(20) NOT NULL,
    failed_attempts INT NOT NULL DEFAULT 0,
    revision BIGINT NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) DEFAULT NULL,
    created_at DATETIME(6) NOT NULL,
    delivered_at DATETIME(6) DEFAULT NULL,
    notification_id BIGINT DEFAULT NULL,
    last_error VARCHAR(80) DEFAULT NULL,
    manual_retries INT NOT NULL DEFAULT 0,
    last_retried_by BIGINT DEFAULT NULL,
    last_retried_at DATETIME(6) DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_outbox_notification (notification_id),
    KEY idx_outbox_due (status, next_attempt_at, id),
    KEY idx_outbox_status_id (status, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 单独恢复发件箱时与收件箱版本对齐。V4 之前的库仍由 Flyway 同步升级两张表。
SET @outbox_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
        AND table_name='notification' AND column_name='kind')
    AND NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
        AND table_name='notification_outbox' AND column_name='kind'),
    'ALTER TABLE notification_outbox ADD COLUMN kind VARCHAR(24) NULL', 'SELECT 1');
PREPARE restore_outbox FROM @outbox_ddl;
EXECUTE restore_outbox;
DEALLOCATE PREPARE restore_outbox;
