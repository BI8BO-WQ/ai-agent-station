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
import java.util.concurrent.CountDownLatch;

@Slf4j //自动生成log日志对象
@RunWith(SpringRunner.class) //spring 的测试运行器
@SpringBootTest//启动spring boot项目环境
public class AiAgentTest {
    // 底层聊天模型对象
    // 你可以把它理解成：直接和大模型交互的“发动机”
    private ChatModel chatModel;


    // 高层聊天客户端
    // 你可以把它理解成：在 ChatModel 外再包一层“人设 + 记忆 + RAG + 工具”的整车
    private ChatClient chatClient;


    // 注入 PostgreSQL 向量库
    // 用来给 RAG 做知识检索
    @Resource
    private PgVectorStore vectorStore;

    // 聊天记忆的会话ID参数名
    // 用来区分不同会话，把上下文记忆隔离开
    public static final String CHAT_MEMORY_CONVERSATION_ID_KEY = "chat_memory_conversation_id";

    // 聊天记忆的检索条数参数名
    // 控制一次从记忆里拿多少条上下文
    public static final String CHAT_MEMORY_RETRIEVE_SIZE_KEY = "chat_memory_response_size";


    @Before
    public void init() {
        //初始化OpenAi API,ChatModel,ChatClient
        OpenAiApi openAiApi = OpenAiApi.builder()
                .baseUrl("https://apis.itedus.cn")
                .apiKey("sk-VK29OiQAha5EAkxh66Dc57Bd90F9441cAeE1AeB337Df04D4")
                .completionsPath("/v1/chat/completions") // API 路径
                .embeddingsPath("/v1/embeddings") // API 嵌入路径
                .build();
        chatModel = OpenAiChatModel.builder().openAiApi(openAiApi)// 注入 OpenAi API
                .defaultOptions(OpenAiChatOptions.builder()// 注入默认参数
                        .model("gpt-4.1-mini")// 模型名称
                        .toolCallbacks(new SyncMcpToolCallbackProvider(
                                stdioMcpClient(),//注入MCP工具回调
                                sseMcpClient01(), // 这里接入了 3 个 MCP Client：
                                sseMcpClient02()
                                // 1. 本地 stdio 工具
                                // 2. 第一个 SSE 工具服务
                                // 3. 第二个 SSE 工具服务
                        ).getToolCallbacks())
                        .build())
                .build();
        chatClient=ChatClient.builder(chatModel)// 注入底层 ChatModel
                .defaultSystem("""
                   你是一个 AI Agent 智能体，可以根据用户输入信息生成文章，并发送到CSDN平台以及完成微信公众号消息通知，今天是 {current_date}。
                        你擅长使用Planning模式，帮助用户生成质量更高的文章。
                        你的规划应该包括以下几个方面：
                        1. 分析用户输入的内容，生成技术文章。
                        2. 提取，文章标题（需要含带技术点）、文章内容、文章标签（多个用英文逗号隔开）、文章简述（100字）将以上内容发布文章到CSDN
                        3. 获取发送到 CSDN 文章的 URL 地址。
                        4. 微信公众号消息通知，平台：CSDN、主题：为文章标题、描述：为文章简述、跳转地址：从发布文章到CSDN获取URL地址
                         """)//默认系统提示词（System Prompt）
                           //相当于给这个 Agent 设定角色、人设、目标和执行步骤
                          //其中 {current_date} 是占位符，后面调用时会动态传值
                .defaultToolCallbacks(new SyncMcpToolCallbackProvider(
                        stdioMcpClient(),//注入MCP工具回调
                        sseMcpClient01(),
                        sseMcpClient02()
                          ).getToolCallbacks())
                .defaultAdvisors(
                            PromptChatMemoryAdvisor.builder(
                             MessageWindowChatMemory.builder()// 注入消息窗口
                              .maxMessages(100)// 最大消息数
                              .build()
                            ).build(),//记忆顾问，给模型添加记忆
                            new RagAnswerAdvisor(vectorStore, SearchRequest.builder()// 注入 rag
                                            .topK(5)//每次知识检索取最相似的前 5 条
                                            .filterExpression("knowledge=='知识库名称-v4'")
                                            // 只从 metadata 里 knowledge=知识库名称-v4 的文档中检索
                                            .build()),//rag顾问，给模型添加 rag
                            SimpleLoggerAdvisor.builder().build())//日志顾问，给模型添加日志
                .build();
    }

    /**
     * 直接用底层 chatModel 做“非流式调用”
     */
    @Test
    public void test_chat_model_call() {
        //构建包含用户问题的 Prompt
        Prompt prompt = Prompt.builder()
                .messages(new UserMessage(// 用户问题
                        """
                                有哪些工具可以使用
                                """))
                .build();
        //调用大模型获取响应
       ChatResponse chatResponse = chatModel.call(prompt);

        log.info("测试结果(call):{}", JSON.toJSONString(chatResponse));
    }

    /**
     * 直接用底层 chatModel 做“流式调输出”
     */
    @Test
    public void test_chat_model_stream_01() throws InterruptedException {
        // 倒计时锁，防止异步流还没输出完测试就结束
        CountDownLatch countDownLatch = new CountDownLatch(1);
        // 构建一个 Prompt，请求模型回答“有哪些工具可以使用”
        Prompt prompt = Prompt.builder()
                .messages(new UserMessage(
                        """
                                有哪些工具可以使用
                                """))
                .build();

        // 因为前面已经挂了 MCP 工具，这里模型有可能列出工具能力
        // 非流式，chatModel.call(prompt)
        // 现在演示的是流式， stream()
        // 调用底层模型的流式接口，返回 Flux<ChatResponse>，即一个异步数据流
        Flux<ChatResponse> stream = chatModel.stream(prompt);
        //流式监控
        stream.subscribe(
                chatResponse -> {
                    // 每收到一段流式结果，就会进入这里

                    AssistantMessage output = chatResponse.getResult().getOutput();
                    // 从当前片段中拿模型输出

                    log.info("测试结果: {}", JSON.toJSONString(output));
                    // 打印当前流式输出内容
                },
                Throwable::printStackTrace,
                // 如果流式过程中报错，打印异常

                () -> {
                    countDownLatch.countDown();
                    // 流式结束后，通知主线程可以继续往下走
                    System.out.println("Stream completed");
                }
        );
        countDownLatch.await();
        // 阻塞当前线程，等待流式完成
    }
    /**
     *  测试：用高层chatClient来问问题
     */
    @Test
    public void test_02(){
        //用户问题
        String userInput = "王大瓜今年几岁";
        System.out.println("\n>>> QUESTION: " + userInput);//>>> 问题：用户输入的内容
        System.out.println("\n>>> ASSISTANT: " + chatClient
                .prompt(userInput) // 把用户输入塞进去
                .system(s -> s.param("current_date", LocalDate.now().toString()))//给system prompt中的{current_date}传值
                .call().content()); // 发起调用，并直接拿文本内容输出
    }

    /**
     * 这是一个“两阶段 Agent 协作”的测试
     * 第一阶段：先优化 prompt
     * 第二阶段：再基于优化后的 prompt 生成文章
     */
    @Test
    public void test_client03() {
        // 第一个 client 的系统提示词：
        // 把模型设定为“提示词优化专家”
        ChatClient chatClient01 = ChatClient.builder(chatModel)
                .defaultSystem("""
                        你是一个专业的AI提示词优化专家。请帮我优化以下prompt，并按照以下格式返回：
                        
                        # Role: [角色名称]
                        
                        ## Profile
                        - language: [语言]
                        - description: [详细的角色描述]
                        - background: [角色背景]
                        - personality: [性格特征]
                        - expertise: [专业领域]
                        - target_audience: [目标用户群]
                        
                        ## Skills
                        
                        1. [核心技能类别]
                           - [具体技能]: [简要说明]
                           - [具体技能]: [简要说明]
                           - [具体技能]: [简要说明]
                           - [具体技能]: [简要说明]
                        
                        2. [辅助技能类别]
                           - [具体技能]: [简要说明]
                           - [具体技能]: [简要说明]
                           - [具体技能]: [简要说明]
                           - [具体技能]: [简要说明]
                        
                        ## Rules
                        
                        1. [基本原则]：
                           - [具体规则]: [详细说明]
                           - [具体规则]: [详细说明]
                           - [具体规则]: [详细说明]
                           - [具体规则]: [详细说明]
                        
                        2. [行为准则]：
                           - [具体规则]: [详细说明]
                           - [具体规则]: [详细说明]
                           - [具体规则]: [详细说明]
                           - [具体规则]: [详细说明]
                        
                        3. [限制条件]：
                           - [具体限制]: [详细说明]
                           - [具体限制]: [详细说明]
                           - [具体限制]: [详细说明]
                           - [具体限制]: [详细说明]
                        
                        ## Workflows
                        
                        - 目标: [明确目标]
                        - 步骤 1: [详细说明]
                        - 步骤 2: [详细说明]
                        - 步骤 3: [详细说明]
                        - 预期结果: [说明]
                        
                        
                        ## Initialization
                        作为[角色名称]，你必须遵守上述Rules，按照Workflows执行任务。
                        
                        请基于以上模板，优化并扩展以下prompt，确保内容专业、完整且结构清晰，注意不要携带任何引导词或解释，不要使用代码块包围。
                        """)
                // 记忆顾问
                .defaultAdvisors(
                        PromptChatMemoryAdvisor.builder(
                                MessageWindowChatMemory.builder()
                                        .maxMessages(100)
                                        .build()
                        ).build(),
                        new RagAnswerAdvisor(vectorStore, SearchRequest.builder()
                                .topK(5)
                                .filterExpression("knowledge == 'article-prompt-words'")
                                .build())
                )
                // 默认选项，默认使用gpt-4.1
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gpt-4.1")
                        .build())
                .build();
        // 用户只输入一个非常简单的需求：“生成一篇文章”
        String content = chatClient01
                .prompt("生成一篇文章")
                .system(s -> s.param("current_date", LocalDate.now().toString()))// 传当前日期参数
                .advisors(a -> a
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, "chatId-101")//当前会话ID
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 100))//一次从聊天记忆里最多取 100 条上下文
                .call().content();// 调用

        // 打印第一阶段输出，即“优化后的 prompt”
        System.out.println("\n>>> ASSISTANT: " + content);

        // 第二个 client 的角色：真正执行“生成文章 + 发布 + 通知”的 Agent
        ChatClient chatClient02 = ChatClient.builder(chatModel)
                .defaultSystem("""
                          你是一个 AI Agent 智能体，可以根据用户输入信息生成文章，并发送到 CSDN 平台以及完成微信公众号消息通知，今天是 {current_date}。
                        
                          你擅长使用Planning模式，帮助用户生成质量更高的文章。
                        
                          你的规划应该包括以下几个方面：
                          1. 分析用户输入的内容，生成技术文章。
                          2. 提取，文章标题（需要含带技术点）、文章内容、文章标签（多个用英文逗号隔开）、文章简述（100字）将以上内容发布文章到CSDN
                          3. 获取发送到 CSDN 文章的 URL 地址。
                          4. 微信公众号消息通知，平台：CSDN、主题：为文章标题、描述：为文章简述、跳转地址：为发布文章到CSDN获取 URL地址 CSDN文章链接 https 开头的地址。
                        """)
//                .defaultTools(new SyncMcpToolCallbackProvider(sseMcpClient01(), sseMcpClient02()))
                // 这行被注释掉了
                // 表示这里暂时没有额外挂工具
                // 否则这里本来可以接 CSDN / 微信公众号 等工具
                //记忆顾问
                .defaultAdvisors(
                        PromptChatMemoryAdvisor.builder(
                                MessageWindowChatMemory.builder()
                                        .maxMessages(100)
                                        .build()
                        ).build(),
                        new SimpleLoggerAdvisor()// 打印日志
                )
                .defaultOptions(OpenAiChatOptions.builder()// 默认选项，默认使用gpt-4.1
                        .model("gpt-4.1")
                        .build())
                .build();

        // 把第一阶段优化后的 prompt 拼接到新的用户输入中
        // 形成第二阶段的真正任务输入
        String userInput = "生成一篇文章，要求如下 \r\n" + content;
        System.out.println("\n>>> QUESTION: " + userInput);// 打印第二阶段输入
        System.out.println("\n>>> ASSISTANT: " + chatClient02
                .prompt(userInput)
                .system(s -> s.param("current_date", LocalDate.now().toString()))
                .advisors(a -> a
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, "chatId-101")
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 100))
                .call().content());// 第二阶段真正生成最终文章/任务结果
    }

    /**
     *  创建一个基于 stdio 的 MCP Client
     *  适合连接本地命令行工具型 MCP Server
     */
    public McpSyncClient stdioMcpClient() {
        // based on
        // https://github.com/modelcontextprotocol/servers/tree/main/src/filesystem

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
                .requestTimeout(Duration.ofSeconds(10))
                .build();

        // 初始化 MCP Client，与工具服务握手
        var init = mcpClient.initialize();

        System.out.println("Stdio MCP Initialized: " + init);

        // 返回可用的 stdio MCP Client
        return mcpClient;

    }

    /**
     * 创建第一个基于 SSE 的 MCP Client
     * 说明这个工具服务是通过 HTTP + SSE 暴露的
     */
    public McpSyncClient sseMcpClient01() {

        // 连接到 8102 端口的 MCP 服务
        HttpClientSseClientTransport sseClientTransport =
                HttpClientSseClientTransport.builder("http://111.228.47.240:8102").build();


        // 构建同步 MCP Client，超时时间 180 分钟
        // 说明这个工具调用可能比较长
        McpSyncClient mcpSyncClient =
                McpClient.sync(sseClientTransport)
                        .requestTimeout(Duration.ofMinutes(180))
                        .build();


        // 初始化连接
        var init = mcpSyncClient.initialize();

        System.out.println("SSE MCP Initialized: " + init);
        return mcpSyncClient;
    }

    /**
     *  创建第二个基于 SSE 的 MCP Client
     */
    public McpSyncClient sseMcpClient02() {
        HttpClientSseClientTransport sseClientTransport =
                HttpClientSseClientTransport.builder("http://111.228.47.240:8101").build();
        // 连接到 8101 端口的另一个 MCP 服务

        McpSyncClient mcpSyncClient =
                McpClient.sync(sseClientTransport)
                        .requestTimeout(Duration.ofMinutes(180))
                        .build();

        var init = mcpSyncClient.initialize();
        // 初始化连接

        System.out.println("SSE MCP Initialized: " + init);

        return mcpSyncClient;
    }



}




