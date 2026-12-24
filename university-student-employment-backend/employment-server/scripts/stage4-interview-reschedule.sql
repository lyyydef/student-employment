-- 第四阶段：保留每次面试改期申请和审批历史。
CREATE TABLE IF NOT EXISTS interview_reschedule_request (
    id BIGINT NOT NULL AUTO_INCREMENT,
    interview_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    original_time DATETIME NOT NULL,
    proposed_time DATETIME NOT NULL,
    reason VARCHAR(200) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at DATETIME NOT NULL,
    decided_at DATETIME DEFAULT NULL,
    decided_by BIGINT DEFAULT NULL,
    decision_note VARCHAR(200) DEFAULT NULL,
    pending_interview_id BIGINT GENERATED ALWAYS AS
        (CASE WHEN status = 'PENDING' THEN interview_id ELSE NULL END) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_reschedule_pending (pending_interview_id),
    KEY idx_reschedule_interview (interview_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
