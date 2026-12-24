ALTER TABLE company
    ADD COLUMN industry VARCHAR(50) DEFAULT NULL,
    ADD COLUMN introduction VARCHAR(1200) DEFAULT NULL,
    ADD COLUMN workplace VARCHAR(500) DEFAULT NULL,
    ADD COLUMN perks VARCHAR(300) DEFAULT NULL;

ALTER TABLE job
    ADD COLUMN city VARCHAR(40) DEFAULT NULL,
    ADD COLUMN address VARCHAR(200) DEFAULT NULL,
    ADD COLUMN job_type VARCHAR(16) DEFAULT NULL,
    ADD COLUMN education VARCHAR(20) DEFAULT NULL,
    ADD COLUMN graduation_year INT DEFAULT NULL,
    ADD COLUMN headcount INT DEFAULT NULL,
    ADD COLUMN days_per_week INT DEFAULT NULL,
    ADD COLUMN intern_months INT DEFAULT NULL,
    ADD COLUMN deadline DATE DEFAULT NULL,
    ADD COLUMN benefits VARCHAR(200) DEFAULT NULL;

CREATE TABLE IF NOT EXISTS student_job_mark (
    user_id BIGINT NOT NULL,
    job_id BIGINT NOT NULL,
    title VARCHAR(100) NOT NULL,
    company_name VARCHAR(100) NOT NULL,
    saved_at DATETIME(6) NULL,
    viewed_at DATETIME(6) NULL,
    PRIMARY KEY (user_id, job_id),
    KEY idx_mark_saved (user_id, saved_at, job_id),
    KEY idx_mark_viewed (user_id, viewed_at, job_id),
    CONSTRAINT fk_mark_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS student_job_preference (
    user_id BIGINT NOT NULL,
    position_name VARCHAR(60),
    city VARCHAR(40),
    industry VARCHAR(50),
    job_type VARCHAR(16),
    min_salary INT,
    available_from DATE,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_preference_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
