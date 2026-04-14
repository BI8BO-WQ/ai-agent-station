package cn.bugstack.ai.domain.agent.service.armory;

import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.enums.AiAgentEnumVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientModelVO;
import cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import com.alibaba.fastjson.JSON;
import io.modelcontextprotocol.client.McpSyncClient;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.stereotype.Service;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
public class AiClientModeNode extends AbstractArmorySupport {

    @Resource
    private AiClientAdvisorNode aiClientAdvisorNode;
    // 注入下一个节点：Advisor 节点
    @Override
    protected String doApply(ArmoryCommandEntity requestParameter, DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        log.info("Ai Agent 构建节点，Mode 对话模型{}", JSON.toJSONString(requestParameter));

        //1. 从上下文取出 model 配置数据
        List<AiClientModelVO> aiClientModelList = dynamicContext.getValue(dataName());
        log.info("当前上下文中的 aiClientModelList = {}", JSON.toJSONString(aiClientModelList));

        // 2. 如果没有数据，说明当前没有需要构建的 model
        if (aiClientModelList == null || aiClientModelList.isEmpty()) {
            log.warn("没有需要被初始化的 ai client model");
            return router(requestParameter, dynamicContext);
        }


        // 3. 遍历每一个 model 配置
        for (AiClientModelVO modelVO  : aiClientModelList) {
            log.info("准备注册 modelId = {}, apiId ={}, toolMcpIds = {}",
                    modelVO.getModelId(), modelVO.getApiId(), JSON.toJSONString(modelVO.getToolMcpIds()));
            // 获取当前model关联的 API Bean 对象
            // 也就是前面 AiClientApiNode 已经注册好的对象
            OpenAiApi openAiApi = getBean(AiAgentEnumVO.AI_CLIENT_API.getBeanName(modelVO.getApiId()));
            log.info("从容器获取 api bean = {}", AiAgentEnumVO.AI_CLIENT_API.getBeanName(modelVO.getApiId()));

            // 如果这里拿不到，说明前面的 API 节点没有注册成功，或者 beanName 对不上
            if (null == openAiApi) {
                throw new RuntimeException("mode 2 api is null");
            }

            //4. 获取当前模型关联的 Tool MCP Bean 对象
            // 用来收集当前 model 绑定的 MCP 工具 Bean
            List<McpSyncClient> mcpSyncClients = new ArrayList<>();
            // 从 Spring 容器中按名称拿到 MCP Bean
            // 这些 Bean 是前面 AiClientToolMcpNode 注册的
            for (String toolMcpId : modelVO.getToolMcpIds()) {
                log.info("从容器获取 tool bean = {}", AiAgentEnumVO.AI_CLIENT_TOOL_MCP.getBeanName(toolMcpId));
                McpSyncClient mcpSyncClient = getBean(AiAgentEnumVO.AI_CLIENT_TOOL_MCP.getBeanName(toolMcpId));
                mcpSyncClients.add(mcpSyncClient);
            }

            // 实例化对话模型（如果有其他模型对接，可以使用 one-api 服务，转换为 openai 模型格式）
            OpenAiChatModel chatModel = OpenAiChatModel.builder()
                    .openAiApi(openAiApi)
                    .defaultOptions(
                            OpenAiChatOptions.builder()
                                    .model(modelVO.getModelName())
                                    .toolCallbacks(new  SyncMcpToolCallbackProvider(mcpSyncClients).getToolCallbacks())
                                    // 把 MCP 工具转成 tool callbacks，挂到 ChatModel 上
                                    .build())
                    .build();
            String beanName = beanName(modelVO.getModelId());
            log.info("准备注册 model bean = {}", beanName);

            // 把 ChatModel 注册进 Spring
            // 注册 Bean 对象
            registerBean(beanName(modelVO.getModelId()), OpenAiChatModel.class, chatModel);
        }

        return router(requestParameter, dynamicContext);

    }
    @Override
    public StrategyHandler<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> get(ArmoryCommandEntity requestParameter, DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        // 当前先走默认结束节点
        // 后面如果继续做 model 节点，可以把这里改成下一个节点
        return aiClientAdvisorNode;
    }

    @Override
    protected String beanName(String beanId) {
        return AiAgentEnumVO.AI_CLIENT_MODEL.getBeanName(beanId);
    }

    @Override
    protected String dataName() {
        return AiAgentEnumVO.AI_CLIENT_MODEL.getDataName();
    }

}

