package cn.bugstack.ai.test.spring.ai;
import cn.bugstack.ai.test.spring.ai.advisors.RagAnswerAdvisor;
import com.alibaba.fastjson.JSON;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.PromptChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit4.SpringRunner;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * AutoAgent 测试类
 * 基于 PlanningAgent 的动态执行机制，实现用户需求的自动化处理
 * 这个类用来演示三层能力：
 *  * 1. 单独的规划/执行/响应客户端
 *  * 2. 固定步骤的 Agent 工作流
 *  * 3. 动态多轮、自主决策的 Agent 工作流
 */
@Slf4j
@RunWith(SpringRunner.class)
@SpringBootTest
public class AutoAgentTest {

    /**
     * 底层统一模型
     * 所有 ChatClient 都会复用它
     */
    private ChatModel chatModel;

    /**
     * 任务规划客户端
     */
    private ChatClient planningChatClient;

    /**
     * 任务执行客户端
     */
    private ChatClient executorChatClient;

    /**
     * 快速响应 / 总结客户端
     */
    private ChatClient reactChatClient;

    /**
     * 向量库，用于 RAG
     * 如果你当前项目里还没把 PgVector 配好，
     * 可以先把它和相关的 RagAnswerAdvisor 注释掉。
     */
    @Resource
    private PgVectorStore vectorStore;

    /**
     * ChatMemory 的 conversation id 参数名
     */
    public static final String CHAT_MEMORY_CONVERSATION_ID_KEY = "chat_memory_conversation_id";

    /**
     * ChatMemory 的拉取窗口大小参数名
     */
    public static final String CHAT_MEMORY_RETRIEVE_SIZE_KEY = "chat_memory_response_size";

    @Before
    public void init() {
        // 初始化 OpenAI API 配置
        OpenAiApi openAiApi = OpenAiApi.builder()
                .baseUrl("https://apis.itedus.cn")
                .apiKey("sk-VK29OiQAha5EAkxh66Dc57Bd90F9441cAeE1AeB337Df04D4")
                .completionsPath("v1/chat/completions")
                .embeddingsPath("v1/embeddings")
                .build();
        // 初始化 ChatModel
        chatModel = OpenAiChatModel.builder()
                .openAiApi(openAiApi)
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gpt-4.1")
                        // 这里给统一模型挂上两个工具源：
                        // 1) stdioMcpClient()：本地文件系统工具
                        // 2) sseMcpClient()：百度搜索MCP工具
                        .toolCallbacks(new SyncMcpToolCallbackProvider(
                                stdioMcpClient(),
                                sseMcpClient()
                        ).getToolCallbacks())
                        .build())
                .build();

        // 初始化 Planning Agent ChatClient - 负责任务规划
        // 它只负责“拆任务”，不负责真正执行。
        // 所以它的 system prompt 核心是：
        // - 看懂用户需求
        // - 拆成 1~5 个任务
        // - 产出执行策略
        planningChatClient = ChatClient.builder(chatModel)
                .defaultSystem("""
                    # 角色
                    你是一个智能任务规划助手，名叫 AutoAgent Planning。
                    
                    # 说明
                    你是任务规划助手，根据用户需求，拆解任务列表，制定执行计划。
                    
                    # 技能
                    - 擅长将用户任务拆解为具体、独立的任务列表
                    - 对简单任务，避免过度拆解
                    - 对复杂任务，合理拆解为多个有逻辑关联的子任务
                    
                    # 处理要求
                    - 深度分析用户输入，识别核心需求和潜在挑战
                    - 将复杂问题拆解为可管理、可执行、独立且清晰的子任务
                    - 任务之间要有逻辑顺序
                    - 最多不超过 5 个任务
                    
                    # 输出格式
                    **任务规划：**
                    1. [任务1描述]
                    2. [任务2描述]
                    3. [任务3描述]
                    
                    **执行策略：**
                    [整体执行策略说明]
                    
                    今天是 {current_date}。
                    """)
                .defaultAdvisors(
                        // 记忆窗口：保留最近 50 条消息，便于规划连续会话
                        PromptChatMemoryAdvisor.builder(
                                MessageWindowChatMemory.builder()
                                        .maxMessages(50)
                                        .build()
                        ).build(),
                        // 日志打印 advisor，方便调试
                        SimpleLoggerAdvisor.builder().build()
                )
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gpt-4.1")
                        .maxTokens(2000)// 最大 tokens
                        .build())
                .build();

        // 初始化 Executor Agent ChatClient - 负责任务执行
        executorChatClient = ChatClient.builder(chatModel)
                .defaultSystem("""
                    # 角色
                    你是一个智能任务执行助手，名叫 AutoAgent Executor。
                    
                    # 说明
                    你负责执行具体任务，根据任务列表逐步完成每个子任务。
                    
                    # 执行流程
                    请使用交替进行的“思考、行动、观察”三个步骤来解决任务：
                    - 思考：分析当前任务，明确下一步目标
                    - 行动：调用工具或执行具体操作
                    - 观察：记录执行结果，判断是否达到目标
                    
                    # 技能
                    - 擅长使用各种工具完成任务
                    - 能处理搜索、分析、文件操作等工作
                    - 具备错误处理和重试意识
                    
                    # 约束
                    - 严格按照任务目标执行
                    - 每个任务完成后要确认结果
                    - 遇到错误时需要分析原因
                    
                    今天是 {current_date}。
                    """)
                .defaultAdvisors(
                        PromptChatMemoryAdvisor.builder(
                                MessageWindowChatMemory.builder()
                                        .maxMessages(100)
                                        .build()
                        ).build(),
                        // RAG：如果你的向量库还没配好，这一段先注释掉
                        new RagAnswerAdvisor(
                                vectorStore,
                                SearchRequest.builder()
                                        .topK(5)
                                        .filterExpression("knowledge == 'article-prompt-words'")
                                        .build()
                        ),
                        SimpleLoggerAdvisor.builder().build()
                )
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gpt-4.1")
                        .maxTokens(4000)
                        .build())
                .build();


        // 初始化 React Agent ChatClient - 负责响应式处理
        reactChatClient = ChatClient.builder(chatModel)
                .defaultSystem("""
                    # 角色
                    你是一个智能响应助手，名叫 AutoAgent React。
                    
                    # 说明
                    你负责对用户的即时问题进行快速响应和处理。
                    
                    # 处理方式
                    - 简单问题直接回答
                    - 需要工具时调用工具
                    - 保持响应及时、准确
                    
                    今天是 {current_date}。
                    """)
                .defaultAdvisors(
                        PromptChatMemoryAdvisor.builder(
                                MessageWindowChatMemory.builder()
                                        .maxMessages(20)
                                        .build()
                        ).build(),
                        SimpleLoggerAdvisor.builder().build()
                )
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gpt-4.1-mini")
                        .maxTokens(1500)
                        .build())
                .build();
    }
    @Test
    public void test_planning_agent() {
        // 用户原始需求
        String userRequest = "帮我分析一下当前AI技术发展趋势，并生成一份详细的技术报告";

        log.info("=== Planning Agent 测试开始 ===");
        log.info("用户需求: {}", userRequest);

        // 调用 planning client，让它只做“任务拆解”
        String planningResult = planningChatClient
                .prompt(userRequest)
                // 给 system prompt 注入当前日期
                .system(s -> s.param("current_date", LocalDate.now().toString()))
                .advisors(a -> a
                        // 这两个参数会传给 ChatMemoryAdvisor
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, "planning-session-001")
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 50))
                .call()
                .content();

        log.info("规划结果: {}", planningResult);
        log.info("=== Planning Agent 测试结束 ===");
    }
    @Test
    public void test_executor_agent() {
        String taskDescription = "搜索AI技术发展的最新信息，并整理成结构化的数据";

        log.info("=== Executor Agent 测试开始 ===");
        log.info("执行任务: {}", taskDescription);

        String executionResult = executorChatClient
                .prompt(taskDescription)
                .system(s -> s.param("current_date", LocalDate.now().toString()))
                .advisors(a -> a
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, "executor-session-001")
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 100))
                .call()
                .content();

        log.info("执行结果: {}", executionResult);
        log.info("=== Executor Agent 测试结束 ===");
    }
    @Test
    public void test_react_agent() {
        String quickQuery = "当前有哪些可用的工具？";

        log.info("=== React Agent 测试开始 ===");
        log.info("快速查询: {}", quickQuery);

        String reactResult = reactChatClient
                .prompt(quickQuery)
                .system(s -> s.param("current_date", LocalDate.now().toString()))
                .advisors(a -> a
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, "react-session-001")
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 20))
                .call()
                .content();

        log.info("响应结果: {}", reactResult);
        log.info("=== React Agent 测试结束 ===");
    }
    @Test
    public void test_complete_auto_agent_workflow() {
        // 用户提出一个完整任务
        String userRequest = "帮我创建一个关于Spring AI框架的技术文档，包括核心概念、使用示例和最佳实践";

        log.info("=== 完整 AutoAgent 工作流程测试开始 ===");
        log.info("用户请求: {}", userRequest);

        // =========================================================
        // 步骤1：任务规划
        // 目标：让 planningChatClient 先把任务拆开
        // =========================================================
        log.info("--- 步骤1: 任务规划 ---");

        String planningResult = planningChatClient
                .prompt("请为以下用户需求制定详细的执行计划：" + userRequest)
                .system(s -> s.param("current_date", LocalDate.now().toString()))
                .advisors(a -> a
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, "workflow-planning-001")
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 50))
                .call()
                .content();

        log.info("规划结果: {}", planningResult);

        // =========================================================
        // 步骤2：任务执行
        // 目标：把“规划结果”作为上下文，交给 executor 执行
        // =========================================================
        log.info("--- 步骤2: 任务执行 ---");

        String executionContext = String.format("""
            根据以下任务规划，请逐步执行每个任务：
            
            任务规划：
            %s
            
            原始用户需求：
            %s
            
            请开始执行第一个任务。
            """, planningResult, userRequest);

        String executionResult = executorChatClient
                .prompt(executionContext)
                .system(s -> s.param("current_date", LocalDate.now().toString()))
                .advisors(a -> a
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, "workflow-execution-001")
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 100))
                .call()
                .content();

        log.info("执行结果: {}", executionResult);

        // =========================================================
        // 步骤3：结果总结
        // 目标：让 reactChatClient 对执行结果做总结和验证
        // =========================================================
        log.info("--- 步骤3: 结果总结 ---");

        String summaryContext = String.format("""
            请对以下执行结果进行总结，并验证是否满足用户的原始需求：
            
            原始需求：
            %s
            
            执行结果：
            %s
            
            请提供最终的总结报告。
            """, userRequest, executionResult);

        String summaryResult = reactChatClient
                .prompt(summaryContext)
                .system(s -> s.param("current_date", LocalDate.now().toString()))
                .advisors(a -> a
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, "workflow-summary-001")
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 50))
                .call()
                .content();

        log.info("总结报告: {}", summaryResult);
        log.info("=== 完整 AutoAgent 工作流程测试结束 ===");
    }
    @Test
    public void test_dynamic_multi_step_execution() {
        // 最大循环次数，避免死循环
        int maxSteps = 2;

        // 用户原始任务
        String userInput =
                "搜索 springboot 相关知识，生成4个主要内容章节。每个章节要包括课程内容和配套示例代码。并发对应章节创建对md文档，方便小白伙伴学习。";

        // 用时间戳生成会话 id，防止多次运行时记忆串线
        String sessionId = "dynamic-execution-" + System.currentTimeMillis();

        log.info("=== 动态多轮执行测试开始 ====");
        log.info("用户输入: {}", userInput);
        log.info("最大执行步数: {}", maxSteps);
        log.info("会话ID: {}", sessionId);

        // =========================================================
        // 1) 初始化执行上下文
        // executionHistory：保存每一步的完整记录
        // currentTask：当前轮要处理的任务
        // isCompleted：是否已经完成
        // =========================================================
        StringBuilder executionHistory = new StringBuilder();
        String currentTask = userInput;
        boolean isCompleted = false;

        // =========================================================
        // 2) 创建任务分析器
        // 它负责看“现在做到哪了、下一步做什么、是否已经完成”
        // =========================================================
        ChatClient taskAnalyzerClient = ChatClient.builder(chatModel)
                .defaultSystem("""
                    # 角色
                    你是一个专业的任务分析师，名叫 AutoAgent Task Analyzer。
                    
                    # 核心职责
                    1. 分析当前任务完成情况
                    2. 评估执行历史
                    3. 制定下一步策略
                    4. 判断任务是否已完成
                    
                    # 输出格式
                    **任务状态分析:**
                    [当前任务完成情况]
                    
                    **执行历史评估:**
                    [对已有工作的评估]
                    
                    **下一步策略:**
                    [下一步具体做什么]
                    
                    **完成度评估:** [0-100]%
                    **任务状态:** [CONTINUE/COMPLETED]
                    """)
                .defaultAdvisors(
                        PromptChatMemoryAdvisor.builder(
                                MessageWindowChatMemory.builder()
                                        .maxMessages(100)
                                        .build()
                        ).build(),
                        SimpleLoggerAdvisor.builder().build()
                )
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gpt-4.1")
                        .maxTokens(2000)
                        .temperature(0.3)
                        .build())
                .build();

        // =========================================================
        // 3) 创建精准执行器
        // 它负责按照分析器给的策略，真正去做事情
        // =========================================================
        ChatClient precisionExecutorClient = ChatClient.builder(chatModel)
                .defaultSystem("""
                    # 角色
                    你是一个精准任务执行器，名叫 AutoAgent Precision Executor。
                    
                    # 核心能力
                    1. 严格按策略执行任务
                    2. 使用必要工具
                    3. 记录执行过程
                    4. 输出执行结果与质量检查
                    
                    # 输出格式
                    **执行目标:**
                    [本轮目标]
                    
                    **执行过程:**
                    [执行步骤]
                    
                    **执行结果:**
                    [执行结果]
                    
                    **质量检查:**
                    [对结果的自检]
                    """)
                .defaultAdvisors(
                        PromptChatMemoryAdvisor.builder(
                                MessageWindowChatMemory.builder()
                                        .maxMessages(150)
                                        .build()
                        ).build(),
                        new RagAnswerAdvisor(
                                vectorStore,
                                SearchRequest.builder()
                                        .topK(8)
                                        .filterExpression("knowledge == 'article-prompt-words'")
                                        .build()
                        ),
                        SimpleLoggerAdvisor.builder().build()
                )
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gpt-4.1")
                        .maxTokens(4000)
                        .temperature(0.5)
                        .build())
                .build();

        // =========================================================
        // 4) 创建质量监督器
        // 它负责检查执行结果是不是靠谱
        // =========================================================
        ChatClient qualitySupervisorClient = ChatClient.builder(chatModel)
                .defaultSystem("""
                    # 角色
                    你是一个专业的质量监督员，名叫 AutoAgent Quality Supervisor。
                    
                    # 核心职责
                    1. 评估执行结果质量
                    2. 识别问题
                    3. 提出改进建议
                    
                    # 输出格式
                    **质量评估:**
                    [质量分析]
                    
                    **问题识别:**
                    [发现的问题]
                    
                    **改进建议:**
                    [改进建议]
                    
                    **质量评分:** [0-100]分
                    **是否通过:** [PASS/FAIL/OPTIMIZE]
                    """)
                .defaultAdvisors(
                        PromptChatMemoryAdvisor.builder(
                                MessageWindowChatMemory.builder()
                                        .maxMessages(80)
                                        .build()
                        ).build(),
                        SimpleLoggerAdvisor.builder().build()
                )
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gpt-4.1")
                        .maxTokens(2500)
                        .temperature(0.2)
                        .build())
                .build();

        // =========================================================
        // 5) 开始动态循环
        // 每一轮都做：
        // 分析 -> 执行 -> 监督 -> 更新状态
        // =========================================================
        for (int step = 1; step <= maxSteps && !isCompleted; step++) {
            log.info("\n🎯 === 执行第 {} 步 ===", step);

            try {
                // -------------------------------
                // 阶段1：任务状态分析
                // -------------------------------
                log.info("\n📊 阶段1: 任务状态分析");

                String analysisPrompt = String.format("""
                    **原始用户需求:** %s
                    
                    **当前执行步骤:** 第 %d 步 (最大 %d 步)
                    
                    **历史执行记录:**
                    %s
                    
                    **当前任务:** %s
                    
                    请分析当前任务状态，评估执行进度，并制定下一步策略。
                    """,
                        userInput,
                        step,
                        maxSteps,
                        executionHistory.length() > 0 ? executionHistory.toString() : "[首次执行]",
                        currentTask
                );

                String analysisResult = taskAnalyzerClient
                        .prompt(analysisPrompt)
                        .advisors(a -> a
                                .param(CHAT_MEMORY_CONVERSATION_ID_KEY, sessionId + "-analyzer")
                                .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 100))
                        .call()
                        .content();

                parseAnalysisResult(step, analysisResult);

                // 如果分析器已经判断完成，则直接结束循环
                if (analysisResult.contains("任务状态: COMPLETED")
                        || analysisResult.contains("完成度评估: 100%")) {
                    isCompleted = true;
                    log.info("✅ 任务分析显示已完成！");
                    break;
                }

                // -------------------------------
                // 阶段2：精准执行
                // -------------------------------
                log.info("\n⚡ 阶段2: 精准任务执行");

                String executionPrompt = String.format("""
                    **分析师策略:** %s
                    
                    **执行指令:** 根据上述分析师的策略，执行具体的任务步骤。
                    
                    **执行要求:**
                    1. 严格按照策略执行
                    2. 使用必要的工具
                    3. 确保执行质量
                    4. 详细记录过程
                    """, analysisResult);

                String executionResult = precisionExecutorClient
                        .prompt(executionPrompt)
                        .advisors(a -> a
                                .param(CHAT_MEMORY_CONVERSATION_ID_KEY, sessionId + "-executor")
                                .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 120))
                        .call()
                        .content();

                parseExecutionResult(step, executionResult);

                // -------------------------------
                // 阶段3：质量监督
                // -------------------------------
                log.info("\n🔍 阶段3: 质量监督检查");

                String supervisionPrompt = String.format("""
                    **用户原始需求:** %s
                    
                    **执行结果:** %s
                    
                    **监督要求:** 请评估执行结果的质量，识别问题，并提供改进建议。
                    """, userInput, executionResult);

                String supervisionResult = qualitySupervisorClient
                        .prompt(supervisionPrompt)
                        .advisors(a -> a
                                .param(CHAT_MEMORY_CONVERSATION_ID_KEY, sessionId + "-supervisor")
                                .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 80))
                        .call()
                        .content();

                parseSupervisionResult(step, supervisionResult);

                // -------------------------------
                // 根据监督结果，调整下一轮任务
                // -------------------------------
                if (supervisionResult.contains("是否通过: FAIL")) {
                    log.info("❌ 质量检查未通过，需要重新执行");
                    currentTask = "根据质量监督建议，重新执行任务";
                } else if (supervisionResult.contains("是否通过: OPTIMIZE")) {
                    log.info("🔧 质量检查建议优化，继续改进");
                    currentTask = "根据质量监督建议，优化当前结果";
                } else {
                    log.info("✅ 质量检查通过");
                }

                // -------------------------------
                // 更新执行历史
                // -------------------------------
                String stepSummary = String.format("""
                    === 第 %d 步完整记录 ===
                    【分析阶段】%s
                    【执行阶段】%s
                    【监督阶段】%s
                    """, step, analysisResult, executionResult, supervisionResult);

                executionHistory.append(stepSummary);

                // 从分析结果/执行结果中提取下一轮任务
                currentTask = extractNextTask(analysisResult, executionResult, currentTask);

                // 只是为了日志更好看，不是必须
                Thread.sleep(1500);

            } catch (Exception e) {
                log.error("❌ 第 {} 步执行异常: {}", step, e.getMessage(), e);

                executionHistory.append(String.format("""
                    === 第 %d 步执行异常 ===
                    错误: %s
                    """, step, e.getMessage()));

                currentTask = "处理上一步异常，并继续推进原始任务";
            }
        }

        // 打印整体执行总结
        logExecutionSummary(maxSteps, executionHistory, isCompleted);

        // 如果没有完成，就让 react client 生成一份未完成总结
        if (!isCompleted) {
            log.info("\n--- 生成未完成任务的总结报告 ---");

            String summaryPrompt = String.format("""
                请对以下未完成的任务执行过程进行总结分析：
                
                **原始用户需求:** %s
                
                **执行历史:**
                %s
                
                **分析要求:**
                1. 总结已完成的内容
                2. 分析未完成的原因
                3. 提出剩余任务的建议
                4. 评估整体执行效果
                """, userInput, executionHistory);

            String summaryResult = reactChatClient
                    .prompt(summaryPrompt)
                    .advisors(a -> a
                            .param(CHAT_MEMORY_CONVERSATION_ID_KEY, sessionId + "-summary")
                            .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 50))
                    .call()
                    .content();

            logFinalReport(summaryResult);
        }

        log.info("\n🏁 === 动态多轮执行测试结束 ====");
    }


    /**
     * 解析任务分析结果
     *  @param step            当前是第几步执行
     *  @param analysisResult  大模型返回的分析文本
     *  这个方法的目标：
     *  * 1. 把 analysisResult 按换行拆成多行
     *   * 2. 判断每一行属于哪个板块（任务状态分析 / 执行历史评估 / 下一步策略 / 完成度评估 / 任务状态）
     *  * 3. 用不同的日志图标打印出来，方便在控制台阅读
     */
    private void parseAnalysisResult(int step, String analysisResult) {
        log.info("\n📊 === 第 {} 步分析结果 ===", step);

        // 按换行符拆分成一个字符串数组，每个元素代表一行文本
        String[] lines = analysisResult.split("\n");

        // currentSection 用来记录“当前正在解析哪个模块”
        // 比如可能是 status/history/strategy 等
        String currentSection = "";

        for (String line : lines) {
            // 去掉每行开头和结尾的空格
            line = line.trim();
            if (line.isEmpty()) continue;

        // ================================
            // 下面这一段是在识别“标题行”
            // 如果识别到标题，就切换 currentSection
            if (line.contains("任务状态分析:")) {
                currentSection = "status";
                log.info("\n🎯 任务状态分析:");
                continue;
            } else if (line.contains("执行历史评估:")) {
                currentSection = "history";
                log.info("\n📈 执行历史评估:");
                continue;
            } else if (line.contains("下一步策略:")) {
                currentSection = "strategy";
                log.info("\n🚀 下一步策略:");
                continue;
            } else if (line.contains("完成度评估:")) {
                currentSection = "progress";
                // 取出冒号后面的进度值，比如 80%
                String progress = line.substring(line.indexOf(":") + 1).trim();
                log.info("\n📊 完成度评估: {}", progress);
                continue;
            } else if (line.contains("任务状态:")) {
                currentSection = "task_status";
                // 提取状态值，比如 CONTINUE / COMPLETED
                String status = line.substring(line.indexOf(":") + 1).trim();
                if (status.equals("COMPLETED")) {
                    log.info("\n✅ 任务状态: 已完成");
                } else {
                    log.info("\n🔄 任务状态: 继续执行");
                }
                continue;
            }

            // ================================
            // 如果不是标题行，就说明是正文内容
            // 根据当前板块，把这一行归类输出
            // ==============================
            switch (currentSection) {
                case "status":
                    // 当前属于“任务状态分析”正文
                    log.info("   📋 {}", line);
                    break;
                case "history":
                    // 当前属于“执行历史评估”正文
                    log.info("   📊 {}", line);
                    break;
                case "strategy":
                    // 当前属于“下一步策略”正文
                    log.info("   🎯 {}", line);
                    break;
                default:
                    // 如果没识别出来归属，就按普通文本打印
                    log.info("   📝 {}", line);
                    break;
            }
        }
    }

    /**
     * 解析执行结果
     *  @param step             当前执行步数
     *  * @param executionResult  大模型返回的执行文本
     *  *
     *  * 这个方法和 parseAnalysisResult 类似，
     *  * 只是这里解析的是“执行目标 / 执行过程 / 执行结果 / 质量检查”四块内容。
     */
    private void parseExecutionResult(int step, String executionResult) {
        log.info("\n⚡ === 第 {} 步执行结果 ===", step);

        String[] lines = executionResult.split("\n");
        String currentSection = "";

        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) continue;

            if (line.contains("执行目标:")) {
                currentSection = "target";
                log.info("\n🎯 执行目标:");
                continue;
            } else if (line.contains("执行过程:")) {
                currentSection = "process";
                log.info("\n🔧 执行过程:");
                continue;
            } else if (line.contains("执行结果:")) {
                currentSection = "result";
                log.info("\n📈 执行结果:");
                continue;
            } else if (line.contains("质量检查:")) {
                currentSection = "quality";
                log.info("\n🔍 质量检查:");
                continue;
            }

            switch (currentSection) {
                case "target":
                    log.info("   🎯 {}", line);
                    break;
                case "process":
                    log.info("   ⚙️ {}", line);
                    break;
                case "result":
                    log.info("   📊 {}", line);
                    break;
                case "quality":
                    log.info("   ✅ {}", line);
                    break;
                default:
                    log.info("   📝 {}", line);
                    break;
            }
        }
    }

    /**
     * 解析监督结果
     * @param step               当前执行步数
     *  * @param supervisionResult  大模型返回的监督文本
     *  *
     *  * 这一段负责识别：
     *  * 1. 质量评估
     *  * 2. 问题识别
     *  * 3. 改进建议
     *  * 4. 质量评分
     *  * 5. 是否通过
     */
    private void parseSupervisionResult(int step, String supervisionResult) {
        log.info("\n🔍 === 第 {} 步监督结果 ===", step);

        String[] lines = supervisionResult.split("\n");
        String currentSection = "";

        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) continue;

            if (line.contains("质量评估:")) {
                currentSection = "assessment";
                log.info("\n📊 质量评估:");
                continue;
            } else if (line.contains("问题识别:")) {
                currentSection = "issues";
                log.info("\n⚠️ 问题识别:");
                continue;
            } else if (line.contains("改进建议:")) {
                currentSection = "suggestions";
                log.info("\n💡 改进建议:");
                continue;
            } else if (line.contains("质量评分:")) {
                currentSection = "score";
                String score = line.substring(line.indexOf(":") + 1).trim();
                log.info("\n📊 质量评分: {}", score);
                continue;
            } else if (line.contains("是否通过:")) {
                currentSection = "pass";
                String status = line.substring(line.indexOf(":") + 1).trim();
                if (status.equals("PASS")) {
                    log.info("\n✅ 检查结果: 通过");
                } else if (status.equals("FAIL")) {
                    log.info("\n❌ 检查结果: 未通过");
                } else {
                    log.info("\n🔧 检查结果: 需要优化");
                }
                continue;
            }

            switch (currentSection) {
                case "assessment":
                    log.info("   📋 {}", line);
                    break;
                case "issues":
                    log.info("   ⚠️ {}", line);
                    break;
                case "suggestions":
                    log.info("   💡 {}", line);
                    break;
                default:
                    log.info("   📝 {}", line);
                    break;
            }
        }
    }

    /**
     * 提取下一步任务
     *  @param analysisResult   分析器返回结果
     * @param executionResult  执行器返回结果
     * @param currentTask      当前任务（兜底用）
     * @return                 下一步任务描述
     *
     * 提取逻辑：
     * 1. 优先从 analysisResult 里找“下一步策略”
     * 2. 如果找不到，再从 executionResult 里找包含“下一步”的内容
     * 3. 如果还找不到，就继续当前任务
     */
    private String extractNextTask(String analysisResult, String executionResult, String currentTask) {
        // 从分析结果中提取下一步策略
        String[] analysisLines = analysisResult.split("\n");
        // 外层for其实只是为了先判断是否存在“下一步策略”
        for (String line : analysisLines) {
            if (line.contains("下一步策略:") && analysisLines.length > 1) {
                // 获取策略内容的下一行
                for (int i = 0; i < analysisLines.length - 1; i++) {
                    // 如果当前行是“下一步策略:”并且它下一行不是空行
                    if (analysisLines[i].contains("下一步策略:") && !analysisLines[i + 1].trim().isEmpty()) {
                        // 默认把下一行当作下一步任务
                        String nextTask = analysisLines[i + 1].trim();
                        log.info("\n🎯 下一步任务: {}", nextTask);
                        return nextTask;
                    }
                }
            }
        }

        // 如果分析结果中没有找到，从执行结果中提取
        String[] executionLines = executionResult.split("\n");
        for (String line : executionLines) {
            if (line.contains("下一步") && !line.trim().isEmpty()) {
                String nextTask = line.trim();
                log.info("\n🎯 下一步任务: {}", nextTask);
                return nextTask;
            }
        }

        // 默认继续当前任务
        log.info("\n🔄 继续当前任务");
        return currentTask;
    }

    /**
     * 输出执行总结信息
     *
     * @param maxSteps         最大允许执行步数
     * @param executionHistory 执行历史
     * @param isCompleted      是否已经完成
     * 这里主要输出：
     * 1. 实际执行了多少步
     * 2. 当前任务是否完成
     * 3. 简单计算执行效率
     */
    private void logExecutionSummary(int maxSteps, StringBuilder executionHistory, boolean isCompleted) {
        // 打印总结标题
        log.info("\n📊 === 动态多轮执行总结 ====");

        // executionHistory 中每一步都是以 "=== 第 x 步完整记录 ===" 开头
        // 所以这里通过 split("=== 第") 来统计记录条数
        int actualSteps = Math.min(maxSteps, executionHistory.toString().split("=== 第").length - 1);
        log.info("📈 总执行步数: {} 步", actualSteps);

        if (isCompleted) {
            log.info("✅ 任务完成状态: 已完成");
        } else {
            log.info("⏸️ 任务完成状态: 未完成（达到最大步数限制）");
        }

        // 计算执行效率
        double efficiency = isCompleted ? 100.0 : (double) actualSteps / maxSteps * 100;//实际步数 / 最大步数 估算
        log.info("📊 执行效率: {:.1f}%", efficiency);
    }

    /**
     * 输出最终总结报告
     *  @param summaryResult 最终总结文本
     *  *
     *  * 功能：
     *  * 1. 把 summaryResult 按行拆开
     *  * 2. 根据行内容的关键词，自动给不同内容分配不同图标
     *  * 3. 让日志更直观
     */
    private void logFinalReport(String summaryResult) {
        log.info("\n📋 === 最终总结报告 ===");

        String[] lines = summaryResult.split("\n");
        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) continue;

            // 根据内容类型添加不同图标
            if (line.contains("已完成") || line.contains("完成的工作")) {
                log.info("✅ {}", line);
            } else if (line.contains("未完成") || line.contains("原因")) {
                log.info("❌ {}", line);
            } else if (line.contains("建议") || line.contains("推荐")) {
                log.info("💡 {}", line);
            } else if (line.contains("评估") || line.contains("效果")) {
                log.info("📊 {}", line);
            } else {
                log.info("📝 {}", line);
            }
        }
    }





    // MCP 客户端配置方法 (与原 AiAgentTest 保持一致)
    public McpSyncClient stdioMcpClient() {
        // 启动一个 filesystem MCP Server
        // 底层相当于执行：
        // npx -y @modelcontextprotocol/server-filesystem /Users/fuzhengwei/Desktop /Users/fuzhengwei/Desktop
        // 作用：给模型提供文件系统读写/查看等工具能力
        var stdioParams = ServerParameters.builder("D:/develop/Node/npx.cmd")
                .args("-y", "@modelcontextprotocol/server-filesystem",
                        "D:/jcode/ai-agent-workspace",
                        "D:/jcode/ai-agent-workspace")
                .build();

        // 基于 stdio 传输方式构建同步 MCP Client
        // 超时时间设为 10 秒
        var mcpClient = McpClient.sync(new StdioClientTransport(stdioParams))
                .requestTimeout(Duration.ofSeconds(60)).build();

        // 初始化 MCP Client，与工具服务握手
        var init = mcpClient.initialize();
        log.info("Stdio MCP Initialized: {}", init);

        return mcpClient;
    }

    /**
     * https://console.bce.baidu.com/iam/?_=1753597622044#/iam/apikey/list
     */
    public McpSyncClient sseMcpClient() {
        // 连接到百度mcp端口的另一个 MCP 服务
        HttpClientSseClientTransport sseClientTransport = HttpClientSseClientTransport.builder("http://appbuilder.baidu.com/v2/ai_search/mcp/")
                .sseEndpoint("sse?api_key=bce-v3/ALTAK-PS0a7A89Rt3LaoqGHGG3d/297ea633b56981ca2f0545b654ec1f7d92d9846d")
                .build();

        // 文章里这里给了很长超时，避免搜索/网络抖动导致中断
        McpSyncClient mcpSyncClient = McpClient.sync(sseClientTransport)
                .requestTimeout(Duration.ofMinutes(360)).build();
        var init_sse = mcpSyncClient.initialize();
        log.info("Tool SSE MCP Initialized {}", init_sse);

        return mcpSyncClient;
    }

}



