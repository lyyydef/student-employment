-- 仅新增两表，可重复执行。旧投递不回填，无法还原历史内容。

-- 第二阶段：不可变简历版本及投递快照。不关联级联删除，保留投递历史。
CREATE TABLE IF NOT EXISTS resume_version (
    id BIGINT NOT NULL AUTO_INCREMENT,
    resume_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    version_no INT NOT NULL,
    reason VARCHAR(30) NOT NULL,
    resume_json LONGTEXT NOT NULL,
    attachments_json LONGTEXT NOT NULL,
    captured_at DATETIME NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_resume_version (resume_id, version_no),
    KEY idx_version_student (student_id, resume_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS application_snapshot (
    application_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    company_id BIGINT NOT NULL,
    resume_version_id BIGINT NOT NULL,
    student_json LONGTEXT NOT NULL,
    job_json LONGTEXT NOT NULL,
    company_name VARCHAR(100),
    captured_at DATETIME NOT NULL,
    PRIMARY KEY (application_id),
    KEY idx_snapshot_version (resume_version_id),
    KEY idx_snapshot_company (company_id, application_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
