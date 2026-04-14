package cn.bugstack.ai.domain.agent.service.armory;

import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.enums.AiAgentEnumVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientApiVO;
import cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
public class AiClientApiNode extends AbstractArmorySupport {

    @Resource
    private AiClientToolMcpNode aiClientToolMcpNode;
    // 注入下一个节点：MCP 工具构建节点
    // 说明 API 构建完成后，不是结束，而是继续构建 MCP 工具

    @Override
    protected String doApply(ArmoryCommandEntity requestParameter, DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        log.info("Ai Agent 构建，API 构建节点 {}", JSON.toJSONString(requestParameter));

        // 1. 从上下文中取出已经加载好的 ai_client_api 数据
        // dataName() 由当前节点自己定义，对应 AI_CLIENT_API 的 dataName
        List<AiClientApiVO> aiClientApiList = dynamicContext.getValue(dataName());

        // 2. 如果没有数据，说明当前没有需要构建的 API
        if (aiClientApiList == null || aiClientApiList.isEmpty()) {
            log.warn("没有需要被初始化的 ai client api");
            return null;
        }

        // 3. 遍历 API 配置，逐个构建 OpenAiApi 对象
        for (AiClientApiVO aiClientApiVO : aiClientApiList) {
            // 构建 OpenAiApi
            OpenAiApi openAiApi = OpenAiApi.builder()
                    .baseUrl(aiClientApiVO.getBaseUrl())
                    .apiKey(aiClientApiVO.getApiKey())    // API Key
                    .completionsPath(aiClientApiVO.getCompletionsPath())  //chat/completions 路径
                    .embeddingsPath(aiClientApiVO.getEmbeddingsPath())
                    .build();

            // 把 OpenAiApi 注册到 Spring 容器
            // beanName(...) 会生成例如 ai_client_api_1001
            registerBean(beanName(aiClientApiVO.getApiId()), OpenAiApi.class, openAiApi);

        }

        // 5. 构建完后继续路由到下一个节点
        return router(requestParameter, dynamicContext);
    }

    @Override
    public StrategyHandler<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> get(ArmoryCommandEntity armoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        //下一个节点
        return aiClientToolMcpNode;
    }
    @Override
    protected String beanName(String beanId) {
        return AiAgentEnumVO.AI_CLIENT_API.getBeanName(beanId);
        // 当前节点生成 Bean 名的规则
        // 比如 apiId=1001 -> ai_client_api_1001
    }

    @Override
    protected String dataName() {
        return AiAgentEnumVO.AI_CLIENT_API.getDataName();
        // 当前节点去上下文里取数据时，用的 key
        // 比如 ai_client_api_data_list
    }

}