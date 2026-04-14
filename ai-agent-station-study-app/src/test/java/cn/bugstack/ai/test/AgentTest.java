package cn.bugstack.ai.test;

import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.enums.AiAgentEnumVO;
import cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.junit4.SpringRunner;


import java.util.Arrays;

@Slf4j
@RunWith(SpringRunner.class)
@SpringBootTest
public class AgentTest {

    // 规则树/节点工厂,从这里拿到整条处理链的入口
    @Resource
    private DefaultArmoryStrategyFactory defaultArmoryStrategyFactory;

    // Spring 容器，用来取出动态注册后的 Bean
    @Resource
    private ApplicationContext applicationContext;

    @Test
    public void test_aiClientApiNode() throws Exception {
        // 1. 拿到规则树入口处理器
        StrategyHandler<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> armoryStrategyHandler =
                defaultArmoryStrategyFactory.armoryStrategyHandler();

        // 2. 发起一次“加载 client=3001”的请求
        String apply = armoryStrategyHandler.apply(
                ArmoryCommandEntity.builder()
                        .commandType(AiAgentEnumVO.AI_CLIENT.getCode())
                        .commandIdList(Arrays.asList("3001"))
                        .build(),
                new DefaultArmoryStrategyFactory.DynamicContext());

        // 3. 从 Spring 容器中取出被动态注册的 OpenAiApi Bean
        OpenAiApi openAiApi = (OpenAiApi) applicationContext.getBean(AiAgentEnumVO.AI_CLIENT_API.getBeanName("1001"));

        // 4. 打印结果，验证确实注册成功
        log.info("测试结果：{}", openAiApi);
    }

    @Test
    public void test_aiClientModelNode() throws Exception {

        StrategyHandler<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> armoryStrategyHandler =
                defaultArmoryStrategyFactory.armoryStrategyHandler();
        // 获取整条装配链入口

        String apply = armoryStrategyHandler.apply(
                ArmoryCommandEntity.builder()
                        .commandType(AiAgentEnumVO.AI_CLIENT.getCode())
                        .commandIdList(Arrays.asList("3001"))
                        .build(),
                new DefaultArmoryStrategyFactory.DynamicContext());
        // 同样先执行完整装配链：
        // RootNode -> ApiNode -> ToolMcpNode -> ModelNode

        OpenAiChatModel openAiChatModel =
                (OpenAiChatModel) applicationContext.getBean(AiAgentEnumVO.AI_CLIENT_MODEL.getBeanName("2001"));
        // 从 Spring 容器中取出注册好的 ChatModel Bean
        // 2001 是数据库里配置的 modelId

        log.info("模型构建:{}", openAiChatModel);
        // 打印构建结果

        Prompt prompt = Prompt.builder()
                .messages(new UserMessage(
                        """
                                有哪些工具可以使用
                                
                                """))
                .build();
        // 构造一个测试 prompt
        // 这里故意让模型调用 filesystem MCP 工具

        ChatResponse chatResponse = openAiChatModel.call(prompt);
        // 使用刚刚动态构建的 ChatModel 发起一次对话

        log.info("测试结果(call):{}", JSON.toJSONString(chatResponse));
        // 打印最终结果，验证：
        // 1. ChatModel 构建成功
        // 2. MCP 工具挂载成功
        // 3. 模型能够正常工作
    }

    @Test
    public void test_aiClient() throws Exception {
        // 当前测试的目标：触发整条装配链，把 client=3001 这一套配置装配成 ChatClient
        // 然后从 Spring 容器中取出来，发起一次真实对话

        StrategyHandler<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> armoryStrategyHandler =
                defaultArmoryStrategyFactory.armoryStrategyHandler();
        // 从装配工厂里拿到整条策略/节点链的入口处理器

        String apply = armoryStrategyHandler.apply(
                ArmoryCommandEntity.builder()
                        .commandType(AiAgentEnumVO.AI_CLIENT.getCode())
                        // 指定当前命令类型是 client
                        // 这样 RootNode 就会按 client 的数据加载策略去查配置

                        .commandIdList(Arrays.asList("3001"))
                        // 指定当前要构建的是 clientId=3001 这一套客户端配置

                        .build(),
                new DefaultArmoryStrategyFactory.DynamicContext());
        // 正式触发整条装配链执行：
        // RootNode -> ApiNode -> ToolNode -> ModelNode -> AdvisorNode -> ClientNode

        ChatClient chatClient =
                (ChatClient) applicationContext.getBean(AiAgentEnumVO.AI_CLIENT.getBeanName("3001"));
        // 从 Spring 容器中取出刚刚动态注册好的 ChatClient
        // 也就是 ai_client_3001

        log.info("客户端构建:{}", chatClient);
        // 打印 ChatClient，确认它已经构建成功

        String content = chatClient.prompt(Prompt.builder()
                        .messages(new UserMessage(
                                """
                                        有哪些工具可以使用
                                        """))
                        .build())
                .call()
                .content();
        // 用刚刚构建好的 ChatClient 发起一次真实对话
        // 问模型“有哪些工具可以使用”
        // 这一步可以验证：
        // 1. ChatClient 是否可用
        // 2. ToolCallbacks 是否挂载成功
        // 3. Advisors 是否已经接入

        log.info("测试结果(call):{}", content);
        // 打印最终问答结果


    }
}

