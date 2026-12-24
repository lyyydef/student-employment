ALTER TABLE interview_record ADD COLUMN alternative_times VARCHAR(128) NULL;

CREATE TABLE IF NOT EXISTS hiring_thread (
    id BIGINT NOT NULL AUTO_INCREMENT,
    job_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    company_user_id BIGINT NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_thread_job_student (job_id, student_user_id, company_user_id),
    KEY idx_thread_company (company_user_id, updated_at),
    KEY idx_thread_student (student_user_id, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS hiring_message (
    id BIGINT NOT NULL AUTO_INCREMENT,
    thread_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL,
    client_id VARCHAR(64) NOT NULL,
    content VARCHAR(1500) NOT NULL,
    resume_version_id BIGINT NULL,
    shared_job_id BIGINT NULL,
    sent_at DATETIME(6) NOT NULL,
    read_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_message_request (thread_id, sender_id, client_id),
    KEY idx_message_thread (thread_id, id),
    KEY idx_message_unread (thread_id, read_at, sender_id),
    CONSTRAINT fk_message_thread FOREIGN KEY (thread_id) REFERENCES hiring_thread(id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS company_talent (
    company_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    application_id BIGINT NOT NULL,
    tags VARCHAR(100) NOT NULL,
    note VARCHAR(600) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (company_id, student_id),
    KEY idx_talent_recent (company_id, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
