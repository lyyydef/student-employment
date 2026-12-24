-- =====================================================================
-- 大学生就业平台 初始数据（P0）
-- 全部使用 INSERT IGNORE（依赖主键/唯一键），可重复执行（幂等）
-- 初始账号（密码均为 123456，BCrypt 加密）：
--   管理员 admin / 123456
--   学生   student1 / 123456
--   企业   company1 / 123456
--   企业   company2 / 123456
-- =====================================================================

-- 1. 系统用户（密码 BCrypt("123456")）
INSERT IGNORE INTO sys_user (id, username, password, role_key, status) VALUES
    (1, 'admin',     '$2a$10$JqQUYNyV.vZ1z6PSzv2w9O5nekXgaLs1vDpsEbMjsaob675CazBm2', 'ADMIN',   1),
    (2, 'student1',  '$2a$10$JqQUYNyV.vZ1z6PSzv2w9O5nekXgaLs1vDpsEbMjsaob675CazBm2', 'STUDENT', 1),
    (3, 'company1',  '$2a$10$JqQUYNyV.vZ1z6PSzv2w9O5nekXgaLs1vDpsEbMjsaob675CazBm2', 'COMPANY', 1),
    (4, 'company2',  '$2a$10$JqQUYNyV.vZ1z6PSzv2w9O5nekXgaLs1vDpsEbMjsaob675CazBm2', 'COMPANY', 1);

-- 2. 学生
INSERT IGNORE INTO student (id, user_id, real_name, major, graduation_year, education) VALUES
    (1, 2, '张三', '计算机科学与技术', 2026, '本科');

-- 3. 企业（均已通过审核，便于直接演示投递闭环；可用注册接口再造“待审核”企业演示审核流程）
INSERT IGNORE INTO company (id, user_id, company_name, license_url, audit_status, reject_reason) VALUES
    (1, 3, '杭州云启科技有限公司', NULL, 'APPROVED', NULL),
    (2, 4, '上海星辉网络有限公司', NULL, 'APPROVED', NULL);

-- 4. 测试职位（均已通过审核）
INSERT IGNORE INTO job (id, company_id, title, description, requirement, salary, major, audit_status) VALUES
    (1, 1, 'Java 开发工程师', '负责公司核心业务系统的后端开发与维护。', '1. 熟悉 Java 21 与 Spring Boot；2. 掌握 MySQL 与 Redis；3. 具备良好的编码习惯。', '10k-15k', '计算机科学与技术', 'APPROVED'),
    (2, 1, '前端开发工程师', '负责 Web 前端页面开发与交互实现。', '1. 熟悉 Vue3 与 Element Plus；2. 掌握 HTML/CSS/JavaScript；3. 了解 Vite 构建。', '9k-14k', '软件工程', 'APPROVED'),
    (3, 1, '产品经理(实习)', '参与需求调研、原型设计与项目推进。', '1. 具备良好的沟通与文档能力；2. 有 Axure/Figma 使用经验者优先。', '6k-9k', '不限', 'APPROVED'),
    (4, 2, '数据分析师', '负责业务数据指标体系搭建与数据分析。', '1. 熟练使用 SQL；2. 掌握 Python 数据分析库；3. 有可视化经验优先。', '11k-16k', '数据科学与大数据技术', 'APPROVED'),
    (5, 2, '软件测试工程师', '负责功能测试、接口测试与自动化脚本编写。', '1. 熟悉测试流程与用例设计；2. 了解 Jmeter/Postman；3. 细心负责。', '8k-12k', '软件工程', 'APPROVED');

-- 5. 学生简历（默认对外使用，含简历标题）
INSERT IGNORE INTO resume (id, student_id, title, is_default, education_json, project_json, skill_json) VALUES
    (1, 1, '张三-Java开发-2026届', 1,
     '[{"school":"XX大学","major":"计算机科学与技术","education":"本科","startDate":"2022-09","endDate":"2026-06"}]',
     '[{"name":"校园二手交易平台","role":"后端开发","description":"基于 Spring Boot 实现商品发布、订单与站内信模块。"}]',
     '["Java","Spring Boot","MySQL","Redis","Git"]');

-- 6. 系统公告
INSERT IGNORE INTO announcement (id, title, content, publisher_id) VALUES
    (1, '欢迎使用大学生就业平台', '平台已上线，祝同学们都能找到心仪的工作！', 1);