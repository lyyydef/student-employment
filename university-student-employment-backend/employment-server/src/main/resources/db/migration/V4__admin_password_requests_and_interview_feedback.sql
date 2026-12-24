CREATE TABLE IF NOT EXISTS account_reset_request (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    requested_at DATETIME NOT NULL,
    handled_by BIGINT NULL,
    handled_at DATETIME NULL,
    handling_note VARCHAR(200) NULL,
    code_hash CHAR(64) NULL,
    expires_at DATETIME NULL,
    credential_version INT NULL,
    PRIMARY KEY (id),
    KEY idx_reset_user (user_id, status, id),
    KEY idx_reset_status (status, id),
    CONSTRAINT fk_reset_request_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

ALTER TABLE notification ADD COLUMN kind VARCHAR(24) NULL;
ALTER TABLE notification_outbox ADD COLUMN kind VARCHAR(24) NULL;
ALTER TABLE interview_record
    ADD COLUMN rejection_note VARCHAR(200) NULL,
    ADD COLUMN evaluation VARCHAR(500) NULL;
