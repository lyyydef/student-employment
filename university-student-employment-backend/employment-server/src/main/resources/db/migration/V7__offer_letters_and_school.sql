CREATE TABLE IF NOT EXISTS offer_letter (
    application_id BIGINT PRIMARY KEY,
    candidate VARCHAR(80) NOT NULL,
    employer VARCHAR(100) NOT NULL,
    position_name VARCHAR(150) NOT NULL,
    pay VARCHAR(100) NOT NULL,
    workplace VARCHAR(200) NOT NULL,
    starts_on DATE,
    probation VARCHAR(80) NOT NULL,
    instructions VARCHAR(500),
    issued_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    extension_status VARCHAR(16),
    extension_reason VARCHAR(200),
    joined_at DATETIME
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS teacher_scope (
    user_id BIGINT PRIMARY KEY,
    major VARCHAR(50) NOT NULL,
    display_name VARCHAR(50) NOT NULL,
    KEY idx_scope_major (major)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS employment_proof (
    application_id BIGINT PRIMARY KEY,
    submitted_major VARCHAR(50) NOT NULL,
    document MEDIUMBLOB NOT NULL,
    status VARCHAR(16) NOT NULL,
    submitted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revision INT NOT NULL DEFAULT 1,
    reviewer_id BIGINT,
    reviewed_at DATETIME,
    reason VARCHAR(200)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
