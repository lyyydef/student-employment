/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.assistant;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class AssistantKnowledge {
    private static final String ANY = "";
    private static final String STUDENT = "STUDENT";
    private static final String COMPANY = "COMPANY";
    private static final String ADMIN = "ADMIN";

    enum Data { NONE, STUDENT_RESUME, STUDENT_APPLICATIONS, COMPANY_PROFILE, COMPANY_JOBS, COMPANY_QUALITY, ADMIN_COUNTS, AI_STATUS }

    record Topic(String role, Data data, String page, List<String> keywords, String title, String guide) {
        int score(String question) {
            return keywords.stream().filter(question::contains).mapToInt(String::length).sum();
        }
    }

    private static final List<Topic> TOPICS = List.of(
            topic(ANY, Data.NONE, "/login", "登录与手机号", "登录,注册,验证码,手机号,短信,绑定,密码",
                    "学生和企业可注册并使用密码登录。首次使用手机号登录，先用原账号登录，在个人菜单绑定手机号并验证当前密码。短信服务未开启时可使用密码登录，不反复请求验证码。"),
            topic(ANY, Data.NONE, "/jobs", "职位大厅", "职位大厅,搜索职位,查职位,搜索,职位详情",
                    "在首页进入职位大厅，可按职位、专业或技能搜索。公开列表只显示审核通过且在招的职位。学生登录后可进入详情页投递或做投前对照。"),
            topic(ANY, Data.NONE, "/events", "校招日历", "校招日历,宣讲会,双选会,校招活动",
                    "首页的校招日历展示已公开活动。打开活动详情可查看时间、地点、介绍及关联职位。报名和签到入口面向学生。"),
            topic(STUDENT, Data.STUDENT_RESUME, "/student/resume", "简历管理与 AI 填入",
                    "简历,ai填入,pdf,扫描件,简历诊断,简历版本,默认简历,教育经历,项目经历,简历优化",
                    "简历管理可维护多份简历并设置默认简历。智能匹配使用默认简历，投递和投前对照可切换简历。AI 简历诊断分析已保存的简历。上传不超过 5 MB 的文字版 PDF 后可点 AI 填入，再核对并保存。当前填入先提取正文，扫描图片或只写在 PDF 表单里的内容可能读不到。Mock 返回不了实际填入内容。"),
            topic(STUDENT, Data.STUDENT_RESUME, "/student/match", "智能匹配与投前对照",
                    "智能匹配,匹配分,匹配度,投前对照,岗位匹配,专业匹配,技能匹配,匹配",
                    "电脑从左栏「求职助手」进入「智能匹配」页签。智能匹配按学生专业和默认简历技能与在招职位规则计分，专业最高 40 分、技能最高 60 分。想知道某个岗位缺哪些经历，可打开职位详情选择简历做投前对照。"),
            topic(STUDENT, Data.STUDENT_APPLICATIONS, "/student/applications", "投递与撤回",
                    "投递,撤回,冷却,额度,还可投,还可以投,还能投,剩几次,重复投,没有回音,无回应,已读",
                    "在职位详情选择投递，电脑从「投递与沟通」→「我的投递」查看进度。每日最多投递 10 个职位，进行中的同岗投递不能重复。撤回后同一职位需等 7 天才可再次投递。解释无回音时，先查看企业是否已读和样本是否足够。"),
            topic(STUDENT, Data.STUDENT_APPLICATIONS, "/student/insight", "投递策略教练",
                    "漏斗,查看率,转化率,投递策略,投递洞察,样本,响应速度",
                    "从「投递与沟通」→「我的投递」打开投递分析，查看查看、面试和录用转化、查看耗时与剩余额度。关注最先掉队的一环。样本不足时先积累同类投递记录，平台对照只用于参考。"),
            topic(STUDENT, Data.STUDENT_APPLICATIONS, "/student/applications", "面试、改期与 Offer",
                    "面试,改期,邀约,初试,复试,终面,offer,录用,练面试",
                    "电脑从「投递与沟通」→「我的投递」查看并确认面试邀约，有时间冲突可在面试操作里申请改期，等企业处理。面试最多三轮，终面通过后到「录用与入职」查看及确认正式 Offer。邀约和 Offer 确认窗口均为 3 天。练面试使用已投岗位生成练习题，练习与正式面试记录独立。"),
            topic(STUDENT, Data.NONE, "/student/events", "活动报名与签到",
                    "报名,取消报名,签到,我的活动,名额,活动提醒",
                    "在校招日历打开已公开的活动并报名，电脑再到「日历与活动」→「我的活动」查看。活动开始前可取消报名。签到须先报名，开放时间为活动开始前 30 分钟至开始后 2 小时。"),
            topic(STUDENT, Data.NONE, "/student/notifications", "学生通知",
                    "通知,红点,消息,提醒,没收到",
                    "工作台的通知中心展示站内消息。收不到面试或 Offer 提醒时，面试从「投递与沟通」→「我的投递」查看实际状态，Offer 到「录用与入职」核对，也可刷新通知中心。"),
            topic(COMPANY, Data.COMPANY_PROFILE, "/enterprise/dashboard", "企业资质与驳回重提",
                    "资质,营业执照,企业认证,企业审核,未通过,驳回,重新提交,审核",
                    "企业工作台可查看资质状态、上传营业执照和保存资料。被驳回时先按页面原因修改，再重新提交。企业资质通过后可发布职位和校招活动，职位与活动还要各自审核。"),
            topic(COMPANY, Data.COMPANY_JOBS, "/enterprise/jobs", "发布职位与招聘状态",
                    "职位管理,发布职位,发职位,发岗位,职位审核,上架,停招,下架,重新开放,职位看不到",
                    "到职位管理新建或修改职位。发布或编辑后进入待审核，通过后才在职位大厅公开。已通过的职位可停止招聘，重新开放需要审核。若按钮不可用，先看企业资质，再看职位状态。"),
            topic(COMPANY, Data.COMPANY_QUALITY, "/enterprise/jobs", "JD 与投递质量",
                    "jd,职位描述,任职要求,简历质量,投递质量,未查看,专业不符,按数据改,职位文案",
                    "职位编辑页可根据岗位名称和重点技能生成职位描述与任职要求草稿。企业工作台的简历质量使用真实投递统计，有足够样本时可在职位编辑页按未查看和专业不符数据改写。企业需核对草稿再保存提交。"),
            topic(COMPANY, Data.NONE, "/enterprise/candidates", "候选人和面试安排",
                    "候选人,筛选,发面试,邀请面试,安排面试,面试题,面试出题,投递管理",
                    "到候选人管理查看本企业投递和已授权的简历，再安排面试。职位编辑页可以按技术面或综合面生成面试问题、追问和观察要点。评价只围绕岗位所需能力。"),
            topic(COMPANY, Data.NONE, "/enterprise/interviews", "面试管理与改期",
                    "面试管理,改期,邀约,复试,终面,录入结果,面试",
                    "到面试管理查看本企业面试、处理改期申请和录入结果。通过后依次进入下一轮，终面通过进入待确认 Offer。"),
            topic(COMPANY, Data.NONE, "/enterprise/offers", "Offer 管理",
                    "offer,录用,终面通过,待确认",
                    "到 Offer 管理查看终面通过后生成的 Offer 和确认状态。候选人确认窗口为 3 天，页面状态以正式招聘流程为准。"),
            topic(COMPANY, Data.COMPANY_PROFILE, "/enterprise/events", "企业校招活动与签到名单",
                    "发布活动,新建活动,活动审核,校招活动,签到名单,报名名单,活动",
                    "资质通过后，在企业端校招活动新建宣讲会、线上活动或双选会，提交审核后才公开。可在本企业活动查看报名名单与签到结果，关联职位须为本企业已通过的职位。"),
            topic(ADMIN, Data.NONE, "", "三类审核入口",
                    "分别在哪里审核,审核流程,审核入口,三个审核,怎么审核",
                    "管理员左侧的企业审核处理企业资质，职位审核处理岗位，活动审核处理宣讲会等校招活动。三个流程分别处理，审核通过前先核对当前记录的主体、内容和状态。"),
            topic(ADMIN, Data.NONE, "/admin/companies", "管理员企业审核",
                    "企业审核,营业执照,企业资质,待审核企业,驳回企业",
                    "在企业审核筛选待审核记录，核对企业资料并选择通过或填写驳回理由。企业资质通过后可提交职位或活动，后续仍需相应审核。"),
            topic(ADMIN, Data.NONE, "/admin/jobs", "管理员职位审核",
                    "职位审核,待审核职位,职位违规,职位驳回,审核职位",
                    "在职位审核筛选待审核职位，核对职责和要求后通过或填写驳回理由。通过才会公开，企业修改已通过职位后会重新送审。"),
            topic(ADMIN, Data.NONE, "/admin/events", "管理员活动审核",
                    "活动审核,审核活动,活动驳回,待审核活动,校招活动",
                    "在活动审核查看企业提交的活动，核对时间地点与内容，选择通过或填写驳回理由。审核通过后才可在校招日历公开。"),
            topic(ADMIN, Data.NONE, "/admin/users", "用户管理与封禁",
                    "用户管理,账号状态,封禁,解封,禁用账号",
                    "在用户管理筛选角色和账号状态，按站内流程处理封禁或解封。操作前核对目标账号和理由。"),
            topic(ADMIN, Data.ADMIN_COUNTS, "/admin/dashboard", "数据看板与统计口径",
                    "数据看板,看板,统计,就业率,入驻,在招,投递量,录用人数,总投递",
                    "数据看板的入驻企业和在招职位分别按审核通过计数，投递是记录数，录用按学生去重，就业率用录用学生除以有有效投递的学生。解读时区分学生人数与投递条数。"),
            topic(ADMIN, Data.AI_STATUS, "/admin/settings", "AI 系统设置与 Mock",
                    "系统设置,mock,sensenova,模型,key,免费优先,降级,ai填入,ai,超时",
                    "系统设置可切换免费优先、自动或固定模型。免费优先依次尝试 SenseNova、智谱 GLM、魔搭、Mock。真实厂商显示未配置时，检查服务器环境变量。已配置只代表有 Key，实际调用结果看回复徽章或后端日志。Mock 只能提供平台问答或演示结果。")
    );

    private AssistantKnowledge() {}

    static List<Topic> find(String role, String question, String previousQuestion, String page) {
        String latest = normalize(question);
        String previous = normalize(previousQuestion);
        List<Topic> visible = TOPICS.stream().filter(t -> t.role().isEmpty() || t.role().equals(role)).toList();
        List<Topic> direct = ranked(visible, latest);
        if (!direct.isEmpty()) {
            return direct;
        }
        if (latest.startsWith("那") || latest.startsWith("还是") || latest.contains("下一步")
                || latest.equals("怎么办") || latest.equals("为什么") || latest.equals("如何处理")) {
            List<Topic> followUp = ranked(visible, previous);
            if (!followUp.isEmpty()) {
                return followUp;
            }
        }
        boolean asksAboutPage = latest.contains("这里") || latest.contains("这个页面") || latest.contains("当前页面")
                || latest.contains("按钮") || latest.contains("报错") || latest.contains("用不了");
        String currentPage = desktopPath(page);
        return currentPage == null || !asksAboutPage ? List.of() : visible.stream()
                .filter(topic -> !topic.page().isEmpty())
                .filter(topic -> currentPage.equals(topic.page()) || currentPage.startsWith(topic.page() + "/"))
                .limit(2).toList();
    }

    private static String desktopPath(String page) {
        if (page == null) {
            return null;
        }
        return switch (page) {
            case "/m/resume" -> "/student/resume";
            case "/m/match" -> "/student/match";
            case "/m/applications" -> "/student/applications";
            case "/m/notifications" -> "/student/notifications";
            case "/m/insight" -> "/student/insight";
            case "/m/profile" -> "/student/applications";
            case "/m/my-events" -> "/student/events";
            case "/m/login" -> "/login";
            default -> page.startsWith("/m/") ? page.substring(2) : page;
        };
    }

    private static List<Topic> ranked(List<Topic> topics, String question) {
        return topics.stream().filter(topic -> topic.score(question) > 0)
                .sorted(Comparator.comparingInt((Topic topic) -> topic.score(question)).reversed())
                .limit(3).toList();
    }

    private static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("\\s+", "").strip();
    }

    private static Topic topic(String role, Data data, String page, String title, String keywords, String guide) {
        return new Topic(role, data, page, List.of(keywords.split(",")), title, guide);
    }
}
