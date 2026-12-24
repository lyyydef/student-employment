-- 在待升级库执行，只读。全部结果应为空；异常数据需业务确认并补正。
SELECT student_id, COUNT(*) AS defaults_count FROM resume
WHERE is_default = 1 GROUP BY student_id HAVING COUNT(*) > 1;
SELECT student_id, job_id, COUNT(*) AS active_count FROM application
WHERE status IN ('SUBMITTED','VIEWED','INTERVIEWING','OFFER_PENDING')
GROUP BY student_id, job_id HAVING COUNT(*) > 1;
SELECT application_id, round, COUNT(*) AS round_count FROM interview_record
GROUP BY application_id, round HAVING COUNT(*) > 1;
SELECT student_id FROM resume GROUP BY student_id HAVING SUM(is_default = 1) = 0;
SELECT id, is_default FROM resume WHERE is_default NOT IN (0,1);
