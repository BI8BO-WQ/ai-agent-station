package cn.bugstack.ai.test.spring.ai;


//    //http://appbuilder.baidu.com/v2/ai_search/mcp/
//    //key bce-v3/ALTAK-PS0a7A89Rt3LaoqGHGG3d/297ea633b56981ca2f0545b654ec1f7d92d9846d

import com.alibaba.fastjson.JSON;
        import io.modelcontextprotocol.client.McpClient;
        import io.modelcontextprotocol.client.McpSyncClient;
        import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
        import lombok.extern.slf4j.Slf4j;
        import org.junit.Test;
        import org.junit.runner.RunWith;
        import org.springframework.ai.chat.messages.UserMessage;
        import org.springframework.ai.chat.model.ChatResponse;
        import org.springframework.ai.chat.prompt.Prompt;
        import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
        import org.springframework.ai.openai.OpenAiChatModel;
        import org.springframework.ai.openai.OpenAiChatOptions;
        import org.springframework.ai.openai.api.OpenAiApi;
        import org.springframework.boot.test.context.SpringBootTest;
        import org.springframework.test.context.junit4.SpringRunner;

        import java.time.Duration;

/**
 * 第一步：先验证 MCP 搜索工具是否接通
 *
 * 这个类的目的非常单纯：
 * 1. 创建一个最小可运行的 ChatModel
 * 2. 给这个 ChatModel挂上 MCP工具回调
 * 3. 发一个“搜索类问题”
 * 4. 看模型能不能借助 MCP 把结果查回来
 */
@Slf4j
@RunWith(SpringRunner.class)
@SpringBootTest
public class AiSearchMCPTest {

    @Test
    public void test_baidu_search_mcp() {
        // 1) 构造一个最小可运行的 OpenAI ChatModel
        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .openAiApi(OpenAiApi.builder()
                        // 你的大模型网关地址
                        .baseUrl("https://apis.itedus.cn")
                        // 你的 key，不要提交到仓库
                        .apiKey("sk-VK29OiQAha5EAkxh66Dc57Bd90F9441cAeE1AeB337Df04D4")
                        .completionsPath("v1/chat/completions")
                        .embeddingsPath("v1/embeddings")
                        .build())
                .defaultOptions(OpenAiChatOptions.builder()
                        // 这里与材料保持一致，先用 gpt-4.1
                        .model("gpt-4.1")
                        // 给模型挂上 MCP 工具回调
                        .toolCallbacks(new SyncMcpToolCallbackProvider(sseMcpClient()).getToolCallbacks())
                        .build())
                .build();

        // 2) 发起一个简单的搜索请求
        ChatResponse response = chatModel.call(
                Prompt.builder()
                        .messages(new UserMessage("搜索小傅哥技术博客有哪些项目"))
                        .build()
        );

        // 3) 打印返回结果
        log.info("测试结果: {}", JSON.toJSONString(response.getResult()));
    }

    /**
     * 构造 SSE 版 MCP Client
     *
     * 这里接的是百度搜索 MCP。
     * 只要 initialize 成功，说明工具链路基本通了。
     */
    private McpSyncClient sseMcpClient() {
        HttpClientSseClientTransport sseClientTransport =
                HttpClientSseClientTransport.builder("http://appbuilder.baidu.com/v2/ai_search/mcp/")
                        // 把下面换成你自己申请的百度 MCP key
                        .sseEndpoint("sse?api_key=bce-v3/ALTAK-PS0a7A89Rt3LaoqGHGG3d/297ea633b56981ca2f0545b654ec1f7d92d9846d")
                        .build();

        McpSyncClient mcpSyncClient = McpClient.sync(sseClientTransport)
                // 文章里这里给了很长超时，避免搜索/网络抖动导致中断
                .requestTimeout(Duration.ofMinutes(360))
                .build();

        var initResult = mcpSyncClient.initialize();
        log.info("Tool SSE MCP Initialized: {}", initResult);

        return mcpSyncClient;
    }
}
