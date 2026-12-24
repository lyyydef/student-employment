ALTER TABLE sys_user
    ADD COLUMN credential_version INT NOT NULL DEFAULT 0,
    ADD COLUMN recovery_code_hash CHAR(64) NULL;

-- Keep the existing account_phone table exclusive to SMS-verified numbers.
CREATE TABLE IF NOT EXISTS account_password_phone (
    user_id BIGINT NOT NULL,
    phone VARCHAR(11) NOT NULL,
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_account_password_phone (phone),
    CONSTRAINT fk_account_password_phone_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
