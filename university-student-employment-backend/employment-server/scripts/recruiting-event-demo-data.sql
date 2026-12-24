-- 仅用于本机演示。请明确选择开发库或独立预览库。
-- 重跑只补齐缺少的场次，不改动已有活动、日期或报名。
INSERT INTO recruiting_event (company_id, job_id, title, event_type, starts_at, location, description, audit_status)
SELECT c.id,
       (SELECT MIN(j.id) FROM job j WHERE j.company_id = c.id AND j.audit_status = 'APPROVED'
          AND j.title LIKE CONCAT('%', demo.job_keyword, '%')),
       demo.title, demo.kind,
       TIMESTAMP(DATE_ADD(DATE(CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+08:00')), INTERVAL demo.day_offset DAY), demo.start_time),
       demo.venue, demo.details, 'APPROVED'
FROM (
    SELECT 'company2' AS account, '【演示】数据分析岗位线上见面会' AS title, 'ONLINE' AS kind,
           1 AS day_offset, '19:00:00' AS start_time, '腾讯会议 · 可提前准备问题' AS venue,
           '了解分析师的一天、校招笔试的准备方向与实际业务案例。活动最后预留 20 分钟答疑。此场次为平台演示。' AS details,
           '数据分析' AS job_keyword
    UNION ALL SELECT 'company1', '【演示】Java 后端校招宣讲', 'TALK', 2, '15:00:00',
           '大学城 · 信息楼 201', '聊聊服务端团队、实习生成长路线和现场投递流程。欢迎携带作品或简历交流。此场次为平台演示。', 'Java'
    UNION ALL SELECT 'company2', '【演示】实习岗位专场双选会', 'FAIR', 3, '10:00:00',
           '学生活动中心 · 一楼展厅', '面向计划暑期实习的学生，现场设置岗位咨询、简历沟通与项目交流。此场次为平台演示。', NULL
    UNION ALL SELECT 'company1', '【演示】产品实习作品集交流', 'ONLINE', 5, '19:30:00',
           '飞书会议 · 自愿分享作品', '招聘同事结合需求分析、原型设计和数据复盘介绍产品实习的日常工作。此场次为平台演示。', '产品经理'
    UNION ALL SELECT 'company2', '【演示】测试工程师开放日', 'TALK', 7, '14:00:00',
           '科技园 · A 座交流室', '演示接口测试与自动化案例，交流软件测试岗位的技能准备、面试形式与实习安排。此场次为平台演示。', '软件测试'
    UNION ALL SELECT 'company1', '【演示】技术岗位校招双选会', 'FAIR', 9, '10:00:00',
           '大学城 · 体育馆东厅', '技术岗位集中交流。参加者可以了解服务端、前端和项目管理方向的岗位需求。此场次为平台演示。', NULL
    UNION ALL SELECT 'company2', '【演示】计算机应届生简历答疑', 'ONLINE', 12, '20:00:00',
           '腾讯会议 · 主题问答', '从项目描述、量化成果、实习经历三方面讲解简历。互动中可匿名提交问题。此场次为平台演示。', NULL
    UNION ALL SELECT 'company1', '【演示】应届研发岗位答疑专场', 'TALK', 16, '14:30:00',
           '图书馆 · 二楼报告厅', '分享校招面试各阶段的准备建议，并说明常见投递与反馈时间。此场次为平台演示。', '前端开发'
) demo
JOIN sys_user u ON u.username = demo.account AND u.role_key = 'COMPANY' AND u.status = 1
JOIN company c ON c.user_id = u.id AND c.audit_status = 'APPROVED'
WHERE DATABASE() IN ('employment_platform', 'employment_calendar_preview')
  AND NOT EXISTS (
    SELECT 1 FROM recruiting_event e WHERE e.company_id = c.id AND e.title = demo.title
  );
