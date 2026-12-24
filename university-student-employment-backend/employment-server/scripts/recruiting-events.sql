-- 校招活动与报名。已有库先执行此文件，再启动新版本。
CREATE TABLE IF NOT EXISTS recruiting_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    job_id BIGINT DEFAULT NULL,
    title VARCHAR(100) NOT NULL,
    event_type VARCHAR(20) NOT NULL,
    starts_at DATETIME NOT NULL,
    location VARCHAR(160) NOT NULL,
    description VARCHAR(1500) NOT NULL,
    audit_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    reject_reason VARCHAR(255) DEFAULT NULL,
    PRIMARY KEY (id),
    KEY idx_recruiting_event_upcoming (audit_status, starts_at, id),
    KEY idx_recruiting_event_company (company_id, id),
    CONSTRAINT fk_recruiting_event_company FOREIGN KEY (company_id) REFERENCES company (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS recruiting_event_registration (
    event_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    registered_at DATETIME NOT NULL,
    PRIMARY KEY (event_id, student_id),
    KEY idx_recruiting_event_student (student_id, event_id),
    CONSTRAINT fk_recruiting_registration_event FOREIGN KEY (event_id) REFERENCES recruiting_event (id) ON DELETE CASCADE,
    CONSTRAINT fk_recruiting_registration_student FOREIGN KEY (student_id) REFERENCES student (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
