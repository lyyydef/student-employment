/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai;

import com.employment.ai.assistant.AssistantContextService;
import com.employment.ai.config.AiProperties;
import com.employment.ai.dto.AiDtos;
import com.employment.ai.dto.AiDtos.AiJob;
import com.employment.ai.dto.AiDtos.AiScenario;
import com.employment.ai.dto.AiDtos.ChatMessage;
import com.employment.ai.dto.AiDtos.ChatRequest;
import com.employment.ai.dto.AiDtos.DiagnosisRequest;
import com.employment.ai.dto.AiDtos.InterviewPracticeRequest;
import com.employment.ai.dto.AiDtos.InterviewQuestionsRequest;
import com.employment.ai.dto.AiDtos.JdRequest;
import com.employment.ai.dto.AiDtos.JdRevisionRequest;
import com.employment.ai.dto.AiDtos.JobFitRequest;
import com.employment.ai.gateway.AiException;
import com.employment.ai.gateway.AiGatewayService;
import com.employment.ai.gateway.AiRateLimiter;
import com.employment.ai.port.ResumeContentPort;
import com.employment.ai.prompt.PromptTemplates;
import com.employment.common.result.Result;
import com.employment.entity.Application;
import com.employment.entity.Job;
import com.employment.service.ApplicationService;
import com.employment.service.CompanyQualityService;
import com.employment.service.CompanyService;
import com.employment.service.JobService;
import com.employment.vo.ResumeFillVO;
import com.employment.vo.CompanyQualityVO;
import com.employment.vo.JobVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpHeaders;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/**
 * AI 端点（三个场景共用一条降级链）
 *
 * 🎤 答辩可讲：控制器返回 {@code StreamingResponseBody} 时**不阻塞**——
 * 推流由 Spring MVC 的异步机制接管，容器请求线程早已释放；
 * 长连接不占 Tomcat 线程，50 并发预算内安全。
 *
 * ── 本类集中了三处"异步返回值"的踩坑经验，改动前请先读注释 ──
 * ① 必须**直接返回** StreamingResponseBody，不能包成 ResponseEntity：
 *    只有 StreamingResponseBodyReturnValueHandler 认识该类型，包一层会落到
 *    HttpMessageConverter，结果是 200 + 空响应体且没有任何异常。
 * ② 校验失败必须**同步写出错误响应**（见 {@link #writeError}），不能抛异常：
 *    异步返回值路径上的异常不会走 @ControllerAdvice；而抛
 *    ResponseStatusException 又会被本工程 GlobalExceptionHandler 的
 *    {@code @ExceptionHandler(Exception.class)} 抢先兜成 500——实测 403/400/429
 *    全部变成 500。直接写响应体最稳，也最直白。
 * ③ 推流必须在 StreamingResponseBody 的 lambda 内**同步等到结束**：
 *    lambda 一返回 Spring 就结束异步请求并关闭响应。
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/ai")
public class AiController {

    /** 单条消息进入模型前的长度上限 */
    private static final int MAX_MESSAGE_LENGTH = 2000;
    /** 简历全文进入模型前的长度上限 */
    private static final int MAX_RESUME_LENGTH = 4000;
    /** 助手对话保留的历史条数 */
    private static final int MAX_HISTORY = 10;

    private final AiPrincipalResolver principalResolver;
    private final AiGatewayService gateway;
    private final AiRateLimiter rateLimiter;
    private final AiProperties properties;
    private final ResumeContentPort resumeContentPort;
    private final ApplicationService applicationService;
    private final AssistantContextService assistantContext;
    private final JobService jobService;
    private final CompanyService companyService;
    private final CompanyQualityService qualityService;
    private final ResumePdfFillService resumePdfFillService;
    private final ThreadPoolTaskExecutor streamExecutor;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * ⚠️ 这里**手写构造器**而不是用 Lombok @RequiredArgsConstructor：
     * 本项目另外还有 notificationExecutor 也是 ThreadPoolTaskExecutor 类型，
     * 必须靠 @Qualifier("aiStreamExecutor") 才能确定注入哪一个。
     * Lombok 默认不会把字段上的 @Qualifier 复制到构造参数上
     * （需要额外配置 lombok.copyableAnnotations），显式构造器最可靠。
     */
    public AiController(AiPrincipalResolver principalResolver,
                        AiGatewayService gateway,
                        AiRateLimiter rateLimiter,
                        AiProperties properties,
                        ResumeContentPort resumeContentPort,
                        ApplicationService applicationService,
                        AssistantContextService assistantContext,
                        JobService jobService,
                        CompanyService companyService,
                        CompanyQualityService qualityService,
                        ResumePdfFillService resumePdfFillService,
                        @Qualifier("aiStreamExecutor") ThreadPoolTaskExecutor streamExecutor) {
        this.principalResolver = principalResolver;
        this.gateway = gateway;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.resumeContentPort = resumeContentPort;
        this.applicationService = applicationService;
        this.assistantContext = assistantContext;
        this.jobService = jobService;
        this.companyService = companyService;
        this.qualityService = qualityService;
        this.resumePdfFillService = resumePdfFillService;
        this.streamExecutor = streamExecutor;
    }

    /**
     * 从学生自己的 PDF 附件抽出可填字段。返回完整 JSON，不走打字机。
     */
    @PostMapping("/resume/fill/{attachmentId}")
    public Result<ResumeFillVO> fillFromPdf(@PathVariable Long attachmentId) {
        AiPrincipal principal = requireLogin();
        requireRole(principal, "STUDENT");
        checkRate(principal);
        return Result.ok(resumePdfFillService.fill(principal.userId(), attachmentId));
    }

    /**
     * ① 简历诊断（限 STUDENT）
     * 后端自读简历拼 prompt——前端**零传参**，"自动带入全文"在后端实现。
     */
    @PostMapping(value = "/resume/diagnosis", produces = "text/event-stream;charset=UTF-8")
    public StreamingResponseBody resumeDiagnosis(
            @RequestBody(required = false) DiagnosisRequest request,
            HttpServletResponse response) {
        try {
            AiPrincipal principal = requireLogin();
            requireRole(principal, "STUDENT");
            checkRate(principal);

            Long resumeId = request == null ? null : request.resumeId();
            String resumeText = resumeContentPort.loadText(principal.userId(), resumeId);
            if (resumeText == null || resumeText.isBlank()) {
                // 端口兜底：不抛 500，给可执行的引导文案
                throw new AiException(400, "请先完善简历后再使用 AI 简历诊断");
            }
            AiJob job = new AiJob(AiScenario.RESUME_DIAGNOSIS, List.of(
                    PromptTemplates.resumeDiagnosisSystem(),
                    new ChatMessage("user", cut(resumeText, MAX_RESUME_LENGTH))));
            return launch(job, response);
        } catch (AiException e) {
            return writeError(response, e);
        }
    }

    /**
     * ② JD 生成（限 COMPANY）
     * 流式输出含【职位描述】/【任职要求】标记，前端解析标记后双文本域实时填充。
     */
    @PostMapping(value = "/job-description", produces = "text/event-stream;charset=UTF-8")
    public StreamingResponseBody jobDescription(
            @RequestBody(required = false) JdRequest request,
            HttpServletResponse response) {
        try {
            AiPrincipal principal = requireLogin();
            requireRole(principal, "COMPANY");
            checkRate(principal);

            if (request == null || request.title() == null || request.title().isBlank()) {
                throw new AiException(400, "请先填写职位名称");
            }
            AiJob job = new AiJob(AiScenario.JOB_DESCRIPTION, List.of(
                    PromptTemplates.jdSystem(),
                    PromptTemplates.jdUser(request)));
            return launch(job, response);
        } catch (AiException e) {
            return writeError(response, e);
        }
    }

    /**
     * ③ 求职助手（三端通用）
     * 无状态对话，前端传最近 10 条历史（由 localStorage 持久化）。
     */
    @PostMapping(value = "/chat", produces = "text/event-stream;charset=UTF-8")
    public StreamingResponseBody chat(
            @RequestBody(required = false) ChatRequest request,
            HttpServletResponse response) {
        try {
            return launch(buildChatJob(request), response);
        } catch (AiException e) {
            return writeError(response, e);
        }
    }

    /**
     * 投前对照。只指出缺口和建议，不生成匹配分。
     */
    @PostMapping(value = "/job-fit", produces = "text/event-stream;charset=UTF-8")
    public StreamingResponseBody jobFit(
            @RequestBody(required = false) JobFitRequest request,
            HttpServletResponse response) {
        try {
            AiPrincipal principal = requireLogin();
            requireRole(principal, "STUDENT");
            checkRate(principal);
            if (request == null || request.jobId() == null) {
                throw new AiException(400, "请选择要对照的职位");
            }
            String resumeText = resumeContentPort.loadText(principal.userId(), request.resumeId());
            if (resumeText == null || resumeText.isBlank()) {
                throw new AiException(400, "简历还是空的，先补一项教育、项目或技能再对照");
            }
            JobVO job = readableJob(request.jobId(), principal);
            AiJob task = new AiJob(AiScenario.JOB_FIT, List.of(
                    PromptTemplates.jobFitSystem(),
                    new ChatMessage("user", """
                            职位：%s
                            企业：%s
                            期望专业：%s
                            职位描述：%s
                            任职要求：%s

                            简历：
                            %s""".formatted(
                            nz(job.getTitle()), nz(job.getCompanyName()), nz(job.getMajor()),
                            cut(nz(job.getDescription()), 1200), cut(nz(job.getRequirement()), 1200),
                            cut(resumeText, MAX_RESUME_LENGTH)))));
            return launch(task, response);
        } catch (AiException e) {
            return writeError(response, e);
        }
    }

    /**
     * 按学生自己的投递练习面试。不写面试记录，不影响正式进度。
     */
    @PostMapping(value = "/interview-practice", produces = "text/event-stream;charset=UTF-8")
    public StreamingResponseBody interviewPractice(
            @RequestBody(required = false) InterviewPracticeRequest request,
            HttpServletResponse response) {
        try {
            AiPrincipal principal = requireLogin();
            requireRole(principal, "STUDENT");
            checkRate(principal);
            if (request == null || request.applicationId() == null) {
                throw new AiException(400, "请选择一份已投递的职位");
            }
            Application application;
            Job job;
            try {
                application = applicationService.requireOwnedByStudent(
                        principal.userId(), request.applicationId());
                job = jobService.requireById(application.getJobId());
            } catch (RuntimeException e) {
                throw new AiException(403, "只能练习自己已投递的职位");
            }
            String answer = request.answer() == null ? "" : request.answer().trim();
            String asked = request.previousQuestion() == null ? "" : request.previousQuestion().trim();
            String user = """
                    职位：%s
                    职位描述：%s
                    任职要求：%s
                    """.formatted(nz(job.getTitle()), cut(nz(job.getDescription()), 800), cut(nz(job.getRequirement()), 800));
            if (request.stage() != null) {
                var history = request.history() == null ? List.<AiDtos.PracticeTurn>of()
                        : request.history().stream().limit(5)
                                .filter(turn -> turn != null && !nz(turn.question()).isBlank() && !nz(turn.answer()).isBlank())
                                .toList();
                if (request.stage() != AiDtos.PracticeStage.QUESTION && history.isEmpty()) {
                    throw new AiException(400, "请先完成至少一轮回答");
                }
                String round = switch (request.round() == null ? AiDtos.PracticeRound.SCREENING : request.round()) {
                    case SCREENING -> "初试，岗位意向、经历和到岗安排";
                    case TECHNICAL -> "复试，岗位实务、案例取舍和验证方法";
                    case FINAL -> "终面，协作、工作预期和录用沟通";
                };
                String difficulty = switch (request.difficulty() == null ? AiDtos.PracticeDifficulty.STANDARD : request.difficulty()) {
                    case BASIC -> "入门，用具体、好理解的问题";
                    case STANDARD -> "标准，通过问题验证关键细节";
                    case CHALLENGE -> "进阶，追问取舍、验证或边界情形";
                };
                var transcript = new StringBuilder();
                for (AiDtos.PracticeTurn turn : history) {
                    transcript.append("\n问题：").append(cut(turn.question(), 500))
                            .append("\n回答：").append(cut(turn.answer(), 750));
                }
                user += "\n面试类型：" + round + "\n难度：" + difficulty + "\n练习记录：" + transcript;
                return launch(new AiJob(AiScenario.INTERVIEW_PRACTICE, List.of(
                        PromptTemplates.interviewPracticeSession(request.stage()),
                        new ChatMessage("user", user))), response);
            }
            if (!answer.isBlank()) {
                user += """

                        上一问：%s
                        学生回答：%s
                        请指出空泛处并追问。""".formatted(cut(nz(asked), 500), cut(answer, MAX_MESSAGE_LENGTH));
            } else {
                user += "\n请只出 3 个练习问题。";
            }
            return launch(new AiJob(AiScenario.INTERVIEW_PRACTICE, List.of(
                    PromptTemplates.interviewPracticeSystem(),
                    new ChatMessage("user", user))), response);
        } catch (AiException e) {
            return writeError(response, e);
        }
    }

    /** 仅按本企业的岗位信息生成结构化面试参考题。 */
    @PostMapping(value = "/interview-questions", produces = "text/event-stream;charset=UTF-8")
    public StreamingResponseBody interviewQuestions(
            @RequestBody(required = false) InterviewQuestionsRequest request, HttpServletResponse response) {
        try {
            AiPrincipal principal = requireLogin();
            requireRole(principal, "COMPANY");
            checkRate(principal);
            if (request == null || request.jobId() == null || request.round() == null) {
                throw new AiException(400, "请选择本企业的职位和面试类型");
            }
            Job job = ownedJob(principal.userId(), request.jobId());
            String round = switch (request.round()) {
                case TECHNICAL -> "技术面";
                case COMPREHENSIVE -> "综合面";
            };
            String position = """
                    面试轮次：%s
                    职位：%s
                    岗位描述：%s
                    岗位要求：%s
                    """.formatted(round, nz(job.getTitle()), cut(nz(job.getDescription()), 1200),
                    cut(nz(job.getRequirement()), 1200));
            return launch(new AiJob(AiScenario.INTERVIEW_QUESTIONS, List.of(
                    PromptTemplates.interviewQuestionsSystem(), new ChatMessage("user", position))), response);
        } catch (AiException e) {
            return writeError(response, e);
        }
    }

    /** 企业按未查看和专业不符两个真实数字改职位描述。不比较薪资。 */
    @PostMapping(value = "/job-description/revise", produces = "text/event-stream;charset=UTF-8")
    public StreamingResponseBody reviseJobDescription(
            @RequestBody(required = false) JdRevisionRequest request,
            HttpServletResponse response) {
        try {
            AiPrincipal principal = requireLogin();
            requireRole(principal, "COMPANY");
            checkRate(principal);
            if (request == null || request.jobId() == null) {
                throw new AiException(400, "请选择要修改的职位");
            }
            Job job = ownedJob(principal.userId(), request.jobId());
            CompanyQualityVO quality = qualityService.quality(principal.userId());
            CompanyQualityVO.JobQuality row = quality.getJobs() == null ? null : quality.getJobs().stream()
                    .filter(item -> job.getId().equals(item.getJobId()))
                    .findFirst()
                    .orElse(null);
            if (row == null) {
                throw new AiException(400, "这份职位还没有足够投递，暂时不能按数据改描述");
            }
            String user = """
                    职位：%s
                    原职位描述：%s
                    原任职要求：%s
                    期望专业：%s
                    收到投递：%d
                    未查看：%d
                    专业不符：%d
                    请只依据未查看和专业不符两项改写。""".formatted(
                    nz(job.getTitle()), cut(nz(job.getDescription()), 1000), cut(nz(job.getRequirement()), 1000),
                    nz(job.getMajor()), row.getReceived(), row.getNotViewed(), row.getMajorMismatch());
            return launch(new AiJob(AiScenario.JD_REVISION, List.of(
                    PromptTemplates.jdRevisionSystem(),
                    new ChatMessage("user", user))), response);
        } catch (AiException e) {
            return writeError(response, e);
        }
    }

    /* ─────────────── 内部 ─────────────── */

    /** 组装助手任务（含角色过滤与长度裁剪），校验失败抛 AiException */
    private AiJob buildChatJob(ChatRequest request) {
        AiPrincipal principal = requireLogin();
        checkRate(principal);

        List<ChatMessage> history = (request == null || request.messages() == null
                ? List.<ChatMessage>of()
                : request.messages())
                .stream()
                // 🎤 只放行 user/assistant——客户端永远无权注入 system 角色（提示词注入防线）
                .filter(message -> message != null
                        && ("user".equals(message.role()) || "assistant".equals(message.role()))
                        && message.content() != null
                        && !message.content().isBlank())
                .map(message -> new ChatMessage(message.role(), cut(message.content(), MAX_MESSAGE_LENGTH)))
                .toList();

        int from = Math.max(0, history.size() - MAX_HISTORY);
        List<ChatMessage> recent = history.subList(from, history.size());
        List<String> questions = recent.stream().filter(m -> "user".equals(m.role())).map(ChatMessage::content).toList();
        if (questions.isEmpty()) {
            throw new AiException(400, "对话内容不能为空");
        }
        String previous = questions.size() > 1 ? questions.get(questions.size() - 2) : "";
        var context = assistantContext.forQuestion(
                principal.userId(), principal.roleKey(), questions.getLast(), previous, cut(nz(request.page()), 180));
        return new AiJob(AiScenario.ASSISTANT, withSystem(PromptTemplates.assistantSystem(context), recent),
                context.fallback());
    }

    private JobVO readableJob(Long jobId, AiPrincipal principal) {
        try {
            return jobService.detail(jobId, principal.userId(), principal.roleKey(), null);
        } catch (RuntimeException e) {
            throw new AiException(404, "职位不存在或未通过审核");
        }
    }

    private Job ownedJob(Long userId, Long jobId) {
        try {
            Job job = jobService.requireById(jobId);
            if (!job.getCompanyId().equals(companyService.getByUserId(userId).getId())) {
                throw new AiException(403, "只能修改本企业的职位");
            }
            return job;
        } catch (AiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AiException(404, "职位不存在");
        }
    }

    private static String nz(String value) {
        return value == null || value.isBlank() ? "（未填写）" : value;
    }

    /**
     * 同步写出业务错误（统一响应体格式），并**返回 null**
     *
     * ⚠️ 为什么返回 null 而不是抛异常：
     *   Spring 的返回值处理器会遍历 HandlerMethodReturnValueHandler，
     *   每个 supportsReturnType 为 true 的都会执行，其中
     *   RequestResponseBodyMethodProcessor 对 null 返回值直接跳过、不写响应体
     *   （见其 handleReturnValue 的 `if (returnValue == null) return;`），
     *   于是我们手写的错误响应不会被覆盖。
     *   相比抛异常，这条路径完全绕开了"异步返回值下 @ExceptionHandler 不生效"
     *   与"GlobalExceptionHandler 的 Exception 兜底把 403/400/429 变成 500"
     *   两个坑——实测这两条路都会导致状态码丢失。
     */
    private StreamingResponseBody writeError(HttpServletResponse response, AiException e) {
        response.setStatus(e.code());
        response.setContentType("application/json;charset=UTF-8");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", e.code());
        body.put("message", e.getMessage());
        body.put("data", null);
        try {
            response.getWriter().write(objectMapper.writeValueAsString(body));
            response.getWriter().flush();
        } catch (IOException ignored) {
            // 客户端可能已断开
        }
        return null;
    }

    /**
     * 构造 SSE 推流
     *
     * 🎤 为什么用 StreamingResponseBody 而不是 SseEmitter？（踩坑记录）
     *   本工程实测：SseEmitter 的 complete() 无法关闭 HTTP 连接——
     *   客户端能收到 data:[DONE]，但连接永久保持，curl 要等 --max-time、
     *   Node 的 res.text() 会永久挂起（用两套独立客户端复现过）。
     *   改用 StreamingResponseBody 后帧由本模块自己拼、推流结束即关响应，
     *   生命周期完全可控。
     *
     * 并发保护：aiStreamExecutor 作为准入闸门（队列 0 + AbortPolicy），
     * 打满立即 TaskRejectedException → 推一条 error 帧提示前端。
     */
    private StreamingResponseBody launch(AiJob job, HttpServletResponse response) {
        response.setContentType("text/event-stream;charset=UTF-8");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
        // 反向代理（Nginx）下禁用缓冲，保证逐字到达而不是攒够一块才发
        response.setHeader("X-Accel-Buffering", "no");

        return outputStream -> {
            // ⚠️ 必须**阻塞等待推流结束**才能从 lambda 返回。
            //    ThreadPoolTaskExecutor.execute() 是异步的：若只 submit 就返回，
            //    StreamingResponseBody 会立刻被判定完成、响应随即关闭，
            //    而推流线程还在写——结果就是"HTTP 200 + 0 字节 + 无异常"。
            //    因此用 FutureTask + get() 把异步任务等成同步语义。
            FutureTask<Void> task = new FutureTask<>(() -> {
                gateway.streamToOutput(job, outputStream);
                return null;
            });
            try {
                streamExecutor.execute(task);
            } catch (TaskRejectedException e) {
                // 并发打满：此刻响应已开始，改不了状态码，推 error 帧让前端提示
                log.warn("AI 并发已满，拒绝请求 scenario={}", job.scenario());
                writeErrorFrame(outputStream, "当前使用人数较多，请稍后再试");
                return;
            }
            try {
                task.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                log.error("AI 推流异常 scenario={}", job.scenario(), e.getCause());
                writeErrorFrame(outputStream, "AI 服务异常，请稍后重试");
            }
        };
    }

    /** 兜底错误帧（响应已开始，无法再改 HTTP 状态码） */
    private void writeErrorFrame(OutputStream outputStream, String message) {
        try {
            String frame = "event:error\ndata:"
                    + objectMapper.writeValueAsString(Map.of("message", message)) + "\n\n";
            outputStream.write(frame.getBytes(StandardCharsets.UTF_8));
            outputStream.flush();
        } catch (IOException ignored) {
            // 客户端可能已断开
        }
    }

    private AiPrincipal requireLogin() {
        AiPrincipal principal = principalResolver.resolve();
        if (principal == null) {
            throw new AiException(401, "请先登录");
        }
        if (principal.userId() == null) {
            throw new AiException(400, "AI 模块认证主体未适配，请联系管理员");
        }
        return principal;
    }

    private void requireRole(AiPrincipal principal, String role) {
        if (!role.equals(principal.roleKey())) {
            throw new AiException(403, "当前账号无权使用该 AI 功能");
        }
    }

    private void checkRate(AiPrincipal principal) {
        if (!rateLimiter.tryAcquire(principal.userId(), properties.getRateLimitPerMinute())) {
            throw new AiException(429,
                    "AI 功能每分钟限用 " + properties.getRateLimitPerMinute() + " 次，请稍后再试");
        }
    }

    private static String cut(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static List<ChatMessage> withSystem(ChatMessage system, List<ChatMessage> rest) {
        List<ChatMessage> all = new ArrayList<>(rest.size() + 1);
        all.add(system);
        all.addAll(rest);
        return List.copyOf(all);
    }
}
