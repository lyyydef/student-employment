-- MySQL 8.0.16+。适用于已支持多简历的旧库，仅执行一次。
-- 先执行 stage1-preflight.sql，处理异常后停写、备份，再执行本脚本。
-- 每条 ALTER 原子提交，三条 ALTER 不构成一个事务；中途失败时先 SHOW CREATE TABLE
-- 确认哪些表已升级，再继续未完成的 ALTER。禁止使用客户端 --force 跳过错误。
-- 不删除、合并或自动修改历史业务记录；重复数据会导致唯一约束创建失败。
ALTER TABLE resume
    ADD COLUMN default_student_id BIGINT GENERATED ALWAYS AS
        (CASE WHEN is_default = 1 THEN student_id ELSE NULL END) STORED,
    ADD UNIQUE KEY uk_resume_default_student (default_student_id),
    ADD CONSTRAINT ck_resume_default CHECK (is_default IN (0,1));

ALTER TABLE application
    ADD COLUMN active_job_id BIGINT GENERATED ALWAYS AS
        (CASE WHEN status IN ('SUBMITTED','VIEWED','INTERVIEWING','OFFER_PENDING') THEN job_id ELSE NULL END) STORED,
    ADD UNIQUE KEY uk_app_active_student_job (student_id, active_job_id),
    ADD KEY idx_app_student_created (student_id, create_time);

ALTER TABLE interview_record
    ADD UNIQUE KEY uk_interview_application_round (application_id, round);
