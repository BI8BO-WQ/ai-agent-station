package cn.bugstack.ai.domain.agent.service.armory;

import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.enums.AiAgentEnumVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientSystemPromptVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientVO;
import cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import com.alibaba.fastjson.JSON;
import io.modelcontextprotocol.client.McpSyncClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;


@Slf4j
@Service
public class AiClientNode extends AbstractArmorySupport {
    // 日志 + Spring Bean + 继承公共装配能力

    @Override
    protected String doApply(ArmoryCommandEntity requestParameter,
                             DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        // 当前节点的核心装配逻辑

        log.info("Ai Agent 构建节点，客户端{}", JSON.toJSONString(requestParameter));
        // 打印当前节点日志

        List<AiClientVO> aiClientList = dynamicContext.getValue(dataName());
        // 从上下文中取出客户端配置列表
        // dataName() 会返回 AI_CLIENT 对应的数据 key

        if (null == aiClientList || aiClientList.isEmpty()) {
            return router(requestParameter, dynamicContext);
            // 如果当前没有客户端配置，就直接继续/结束
        }

        Map<String, AiClientSystemPromptVO> systemPromptMap =
                dynamicContext.getValue(AiAgentEnumVO.AI_CLIENT_SYSTEM_PROMPT.getDataName());
        // 从上下文里取出 prompt 的 Map
        // key = promptId
        // value = prompt 配置对象

        for (AiClientVO aiClientVO : aiClientList) {
            // 遍历每一个客户端配置
            // 例如 clientId=3001

            StringBuilder defaultSystem = new StringBuilder("Ai 智能体 \r\n");
            // 初始化默认系统提示词
            // 先给一个固定开头，后面再拼数据库里的 prompt 内容

            List<String> promptIdList = aiClientVO.getPromptIdList();
            // 取出当前客户端关联的 promptId 列表

            for (String promptId : promptIdList) {
                AiClientSystemPromptVO aiClientSystemPromptVO = systemPromptMap.get(promptId);
                // 通过 promptId 从 Map 中直接拿到 prompt 配置

                defaultSystem.append(aiClientSystemPromptVO.getPromptContent());
                // 把每条 prompt 的内容拼接到默认系统提示词里
            }

            OpenAiChatModel chatModel = getBean(aiClientVO.getModelBeanName());
            // 从 Spring 容器中取出当前客户端对应的 ChatModel
            // 比如 ai_client_model_2001
            // 这个 Bean 是前面的 AiClientModelNode 已经注册好的

            List<McpSyncClient> mcpSyncClients = new ArrayList<>();
            // 创建一个列表，用来收集当前客户端要用到的 MCP 工具

            List<String> mcpBeanNameList = aiClientVO.getMcpBeanNameList();
            // 获取 MCP Bean 名列表
            // 例如 ai_client_tool_mcp_5003

            for (String mcpBeanName : mcpBeanNameList) {
                mcpSyncClients.add(getBean(mcpBeanName));
                // 从 Spring 容器中逐个把 MCP Bean 取出来
            }

            List<Advisor> advisors = new ArrayList<>();
            // 创建一个列表，用来收集当前客户端要挂载的 Advisor

            List<String> advisorBeanNameList = aiClientVO.getAdvisorBeanNameList();
            // 获取 advisor Bean 名列表

            for (String advisorBeanName : advisorBeanNameList) {
                advisors.add(getBean(advisorBeanName));
                // 从 Spring 容器中逐个把 Advisor Bean 取出来
            }

            Advisor[] advisorArray = advisors.toArray(new Advisor[]{});
            // 把 List<Advisor> 转成数组
            // 因为 defaultAdvisors(...) 这里更方便接收数组形式

            ChatClient chatClient = ChatClient.builder(chatModel)
                    .defaultSystem(defaultSystem.toString())
                    // 设置默认系统提示词
                    // 这是所有对话默认都会带上的 system prompt

                    .defaultToolCallbacks(new SyncMcpToolCallbackProvider(
                            mcpSyncClients.toArray(new McpSyncClient[]{})
                    ))
                    // 把 MCP 客户端包装成 ToolCallback，挂到 ChatClient 上

                    .defaultAdvisors(advisorArray)
                    // 把 Advisor 挂到 ChatClient 上
                    // 比如 ChatMemory、RAG

                    .build();
            // 正式构建 ChatClient

            registerBean(beanName(aiClientVO.getClientId()), ChatClient.class, chatClient);
            // 把构建好的 ChatClient 注册到 Spring 容器
            // 例如 ai_client_3001
        }

        return router(requestParameter, dynamicContext);
        // 当前节点完成后继续路由
        // 这里 get() 返回默认结束节点，所以链路到这里基本结束
    }

    @Override
    public StrategyHandler<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> get(
            ArmoryCommandEntity requestParameter,
            DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        return defaultStrategyHandler;
        // 当前节点是 3.9 这条装配链的最后一个节点
        // 所以这里返回默认结束处理器
    }

    @Override
    protected String beanName(String id) {
        return AiAgentEnumVO.AI_CLIENT.getBeanName(id);
        // clientId=3001 -> ai_client_3001
    }

    @Override
    protected String dataName() {
        return AiAgentEnumVO.AI_CLIENT.getDataName();
        // 当前节点从上下文里取客户端配置时使用的 key
    }
}

