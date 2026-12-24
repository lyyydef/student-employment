-- Apply after recruiting-events.sql in databases from earlier releases.
CREATE TABLE IF NOT EXISTS recruiting_event_participation (
    event_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    reminded_at DATETIME DEFAULT NULL,
    checked_in_at DATETIME DEFAULT NULL,
    PRIMARY KEY (event_id, student_id),
    CONSTRAINT fk_event_participation_event FOREIGN KEY (event_id)
        REFERENCES recruiting_event (id) ON DELETE CASCADE,
    CONSTRAINT fk_event_participation_student FOREIGN KEY (student_id)
        REFERENCES student (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
