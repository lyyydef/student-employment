-- =====================================================================
-- 大学生就业平台 建表脚本（P0，MySQL 8.0，utf8mb4）
-- 全部使用 CREATE TABLE IF NOT EXISTS，可重复执行（幂等）
-- 存量库约束升级见 scripts/stage1-constraints.sql；本文件仅初始化新表。
-- =====================================================================

-- 1. 系统用户表（RBAC：role_key 区分 STUDENT / COMPANY / ADMIN）
CREATE TABLE IF NOT EXISTS sys_user (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    username    VARCHAR(50)  NOT NULL COMMENT '登录名',
    password    VARCHAR(100) NOT NULL COMMENT 'BCrypt 密文',
    credential_version INT NOT NULL DEFAULT 0,
    recovery_code_hash CHAR(64) NULL,
    role_key    VARCHAR(20)  NOT NULL COMMENT '角色: STUDENT/COMPANY/ADMIN',
    status      TINYINT      NOT NULL DEFAULT 1 COMMENT '账号状态: 1正常 0封禁',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='系统用户表';

-- 账号认证身份，简历联系方式单独存储。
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

CREATE TABLE IF NOT EXISTS account_phone (
    user_id BIGINT      NOT NULL COMMENT '已验证手机号所属账号',
    phone   VARCHAR(11) NOT NULL COMMENT '中国大陆手机号',
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_account_phone (phone),
    CONSTRAINT fk_account_phone_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='账号登录手机号';

CREATE TABLE IF NOT EXISTS account_password_phone (
    user_id BIGINT NOT NULL,
    phone VARCHAR(11) NOT NULL,
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_account_password_phone (phone),
    CONSTRAINT fk_account_password_phone_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- JWT 只存撤销键的哈希和过期时间。
CREATE TABLE IF NOT EXISTS jwt_revocation (
    revocation_key CHAR(64) NOT NULL,
    expires_at BIGINT NOT NULL,
    PRIMARY KEY (revocation_key),
    KEY idx_jwt_revocation_expiry (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 2. 学生表
CREATE TABLE IF NOT EXISTS student (
    id              BIGINT      NOT NULL AUTO_INCREMENT COMMENT '学生ID',
    user_id         BIGINT      NOT NULL COMMENT '关联用户ID',
    real_name       VARCHAR(50)  DEFAULT NULL COMMENT '真实姓名',
    major           VARCHAR(50)  DEFAULT NULL COMMENT '专业',
    graduation_year INT          DEFAULT NULL COMMENT '毕业年份',
    education       VARCHAR(20)  DEFAULT NULL COMMENT '学历',
    PRIMARY KEY (id),
    UNIQUE KEY uk_student_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='学生表';

-- 3. 企业表（audit_status: PENDING/APPROVED/REJECTED；version 乐观锁）
CREATE TABLE IF NOT EXISTS company (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '企业ID',
    user_id       BIGINT       NOT NULL COMMENT '关联用户ID',
    company_name  VARCHAR(100) NOT NULL COMMENT '企业名称',
    industry VARCHAR(50) DEFAULT NULL,
    introduction VARCHAR(1200) DEFAULT NULL,
    workplace VARCHAR(500) DEFAULT NULL,
    perks VARCHAR(300) DEFAULT NULL,
    license_url   VARCHAR(255) DEFAULT NULL COMMENT '营业执照附件路径',
    audit_status  VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT '审核状态',
    reject_reason VARCHAR(255) DEFAULT NULL COMMENT '驳回理由',
    version       INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_company_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='企业表';

-- 4. 职位表（version 乐观锁）
CREATE TABLE IF NOT EXISTS job (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '职位ID',
    company_id    BIGINT       NOT NULL COMMENT '企业ID',
    title         VARCHAR(100) NOT NULL COMMENT '职位名称',
    description   TEXT         COMMENT '职位描述',
    requirement   TEXT         COMMENT '任职要求',
    salary        VARCHAR(50)  DEFAULT NULL COMMENT '薪资范围(文本, 如 8k-12k)',
    major         VARCHAR(50)  DEFAULT NULL COMMENT '期望专业(用于P1智能匹配)',
    city VARCHAR(40) DEFAULT NULL,
    address VARCHAR(200) DEFAULT NULL,
    job_type VARCHAR(16) DEFAULT NULL,
    education VARCHAR(20) DEFAULT NULL,
    graduation_year INT DEFAULT NULL,
    headcount INT DEFAULT NULL,
    days_per_week INT DEFAULT NULL,
    intern_months INT DEFAULT NULL,
    deadline DATE DEFAULT NULL,
    benefits VARCHAR(200) DEFAULT NULL,
    audit_status  VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT '审核状态: PENDING/APPROVED/REJECTED/CLOSED',
    reject_reason VARCHAR(255) DEFAULT NULL COMMENT '驳回理由',
    version       INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_job_company (company_id),
    KEY idx_job_audit_status (audit_status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='职位表';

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

-- 5. 学生简历表（一人可有多份简历，0/1 标记”默认对外使用“的那一份）
CREATE TABLE IF NOT EXISTS resume (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '简历ID',
    student_id     BIGINT       NOT NULL COMMENT '学生ID',
    title          VARCHAR(100) DEFAULT NULL COMMENT '简历标题(如 2026秋招-后端)',
    is_default     TINYINT      NOT NULL DEFAULT 0 COMMENT '是否默认对外使用: 1是 0否',
    education_json TEXT COMMENT '教育经历 JSON',
    project_json   TEXT COMMENT '项目经历 JSON',
    skill_json     TEXT COMMENT '技能 JSON',
    summary        VARCHAR(500) DEFAULT NULL COMMENT '个人简介',
    intention      VARCHAR(100) DEFAULT NULL COMMENT '求职意向',
    phone          VARCHAR(20)  DEFAULT NULL COMMENT '联系电话',
    email          VARCHAR(100) DEFAULT NULL COMMENT '邮箱',
    city           VARCHAR(50)  DEFAULT NULL COMMENT '城市',
    github         VARCHAR(200) DEFAULT NULL COMMENT 'GitHub 或个人主页',
    internship_json TEXT COMMENT '实习经历 JSON',
    campus_json    TEXT COMMENT '校园经历与证书 JSON',
    create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    default_student_id BIGINT GENERATED ALWAYS AS (CASE WHEN is_default = 1 THEN student_id ELSE NULL END) STORED,
    UNIQUE KEY uk_resume_default_student (default_student_id),
    CONSTRAINT ck_resume_default CHECK (is_default IN (0, 1)),
    KEY idx_resume_student (student_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='简历表';

-- ⚠️ 已有旧库升级（MySQL 8.0.29+）：原表有 uk_resume_student 唯一索引，且缺新列。
--    请对存量库手动执行一次迁移（新建库走上方 CREATE 即可，勿重复执行）：
--       ALTER TABLE resume DROP INDEX uk_resume_student;
--       ALTER TABLE resume ADD COLUMN title VARCHAR(100) DEFAULT NULL COMMENT '简历标题' AFTER student_id;
--       ALTER TABLE resume ADD COLUMN is_default TINYINT NOT NULL DEFAULT 0 COMMENT '是否默认' AFTER title;
--       ALTER TABLE resume ADD COLUMN create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间' AFTER skill_json;
--       ALTER TABLE resume ADD COLUMN summary VARCHAR(500) DEFAULT NULL COMMENT '个人简介' AFTER skill_json;
--       ALTER TABLE resume ADD COLUMN intention VARCHAR(100) DEFAULT NULL COMMENT '求职意向' AFTER summary;
--       ALTER TABLE resume ADD COLUMN phone VARCHAR(20) DEFAULT NULL COMMENT '联系电话' AFTER intention;
--       ALTER TABLE resume ADD COLUMN email VARCHAR(100) DEFAULT NULL COMMENT '邮箱' AFTER phone;
--       ALTER TABLE resume ADD COLUMN city VARCHAR(50) DEFAULT NULL COMMENT '城市' AFTER email;
--       ALTER TABLE resume ADD COLUMN github VARCHAR(200) DEFAULT NULL COMMENT 'GitHub或个人主页' AFTER city;
--       ALTER TABLE resume ADD COLUMN internship_json TEXT COMMENT '实习经历 JSON' AFTER github;
--       ALTER TABLE resume ADD COLUMN campus_json TEXT COMMENT '校园经历与证书 JSON' AFTER internship_json;
--       ALTER TABLE resume ADD KEY idx_resume_student (student_id);

-- 6. 简历附件表（仅 PDF，UUID 重命名，本地磁盘存储）
CREATE TABLE IF NOT EXISTS resume_attachment (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '附件ID',
    resume_id   BIGINT       NOT NULL COMMENT '关联简历ID',
    file_name   VARCHAR(255) NOT NULL COMMENT '原始文件名',
    file_path   VARCHAR(255) NOT NULL COMMENT '存储相对路径',
    file_size   BIGINT       DEFAULT NULL COMMENT '文件大小(字节)',
    upload_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
    PRIMARY KEY (id),
    KEY idx_attachment_resume (resume_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='简历附件表';

-- 7. 投递表（学生行锁 + version 乐观锁 + 进行中投递唯一约束）
CREATE TABLE IF NOT EXISTS application (
    id            BIGINT      NOT NULL AUTO_INCREMENT COMMENT '投递ID',
    job_id        BIGINT      NOT NULL COMMENT '职位ID',
    student_id    BIGINT      NOT NULL COMMENT '学生ID',
    resume_id     BIGINT      NOT NULL COMMENT '使用的简历ID',
    status        VARCHAR(30) NOT NULL DEFAULT 'SUBMITTED' COMMENT '主状态',
    reject_reason VARCHAR(50) DEFAULT NULL COMMENT '拒绝/失效原因枚举',
    version       INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '投递时间',
    update_time   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    active_job_id BIGINT GENERATED ALWAYS AS
        (CASE WHEN status IN ('SUBMITTED', 'VIEWED', 'INTERVIEWING', 'OFFER_PENDING') THEN job_id ELSE NULL END) STORED,
    UNIQUE KEY uk_app_active_student_job (student_id, active_job_id),
    KEY idx_app_student_created (student_id, create_time),
    KEY idx_app_student_job (student_id, job_id),
    KEY idx_app_create_time (create_time),
    KEY idx_app_status (status),
    KEY idx_app_job (job_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='投递表';

-- 8. 面试记录表（一轮一条记录；新轮次 INSERT 新行、旧行置为已结束）
CREATE TABLE IF NOT EXISTS interview_record (
    id             BIGINT      NOT NULL AUTO_INCREMENT COMMENT '面试记录ID',
    application_id BIGINT      NOT NULL COMMENT '投递ID',
    round          INT         NOT NULL COMMENT '轮次: 1初试 2复试 3终面',
    status         VARCHAR(30) NOT NULL DEFAULT 'PENDING_CONFIRM' COMMENT 'PENDING_CONFIRM/CONFIRMED/PASSED/FAILED/EXPIRED',
    interview_time DATETIME    DEFAULT NULL COMMENT '约定面试时间',
    alternative_times VARCHAR(128) DEFAULT NULL,
    location       VARCHAR(255) DEFAULT NULL COMMENT '面试地点',
    invite_time    DATETIME    DEFAULT NULL COMMENT '邀约时间',
    confirm_time   DATETIME    DEFAULT NULL COMMENT '学生确认时间',
    feedback_time  DATETIME    DEFAULT NULL COMMENT '企业反馈时间',
    rejection_note VARCHAR(200) DEFAULT NULL,
    evaluation     VARCHAR(500) DEFAULT NULL,
    version        INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_interview_application_round (application_id, round),
    KEY idx_interview_application (application_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='面试记录表';

-- 9. 站内通知表（P0 仅落库，P1 增加 WebSocket 单向推送）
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

CREATE TABLE IF NOT EXISTS notification (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '通知ID',
    user_id     BIGINT       NOT NULL COMMENT '接收用户ID',
    content     VARCHAR(500) NOT NULL COMMENT '通知内容',
    kind        VARCHAR(24)  NULL,
    is_read     TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否已读: 1已读 0未读',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_notify_user_read (user_id, is_read)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='站内通知表';

-- 10. 公告表
CREATE TABLE IF NOT EXISTS announcement (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '公告ID',
    title        VARCHAR(200) NOT NULL COMMENT '公告标题',
    content      TEXT         NOT NULL COMMENT '公告内容',
    publisher_id BIGINT       DEFAULT NULL COMMENT '发布人用户ID',
    publish_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='公告表';

-- 11. 投递状态流转日志表（审计：谁在什么时候把状态从什么改成什么）
CREATE TABLE IF NOT EXISTS application_status_log (
    id             BIGINT      NOT NULL AUTO_INCREMENT COMMENT '日志ID',
    application_id BIGINT      NOT NULL COMMENT '投递ID',
    from_status    VARCHAR(30) DEFAULT NULL COMMENT '原状态',
    to_status      VARCHAR(30) NOT NULL COMMENT '新状态',
    operator_id    BIGINT      DEFAULT NULL COMMENT '操作人用户ID',
    operator_role  VARCHAR(20) DEFAULT NULL COMMENT '操作人角色',
    reason         VARCHAR(255) DEFAULT NULL COMMENT '备注/原因',
    create_time    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    PRIMARY KEY (id),
    KEY idx_log_application (application_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='投递状态流转日志表';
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

-- 第三阶段：待发送事件与送达凭证共用一条记录。
CREATE TABLE IF NOT EXISTS notification_outbox (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    content VARCHAR(500) NOT NULL,
    kind VARCHAR(24) NULL,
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
