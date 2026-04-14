package cn.bugstack.ai.domain.agent.service.armory.business.data.impl;

import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.enums.AiAgentEnumVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientSystemPromptVO;
import cn.bugstack.ai.domain.agent.service.armory.business.data.ILoadDataStrategy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 以客户端clientId串联，加载数据策略
 */
@Slf4j
@Service("aiClientLoadDataStrategy")
public class AiClientLoadDataStrategy implements ILoadDataStrategy {

    // 仓储接口，负责去基础设施层查库
    @Resource
    private cn.bugstack.ai.domain.agent.adapter.repository.IAgentRepository repository;

    // 线程池，用于并发查询多张表
    @Resource
    protected ThreadPoolExecutor threadPoolExecutor;



    @Override
    public void loadData(ArmoryCommandEntity armoryCommandEntity, cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory.DynamicContext dynamicContext) {
        // 从命令对象中拿到 clientId 列表
        List<String> clientIdList = armoryCommandEntity.getCommandIdList();

        // 根据 clientId 查询这个 client 关联的 api 配置
        CompletableFuture<List<cn.bugstack.ai.domain.agent.model.valobj.AiClientApiVO>> aiClientApiListFuture = CompletableFuture.supplyAsync(() -> {
            log.info("查询配置数据(ai_client_api) {}", clientIdList);
            return repository.queryAiClientApiVOListByClientIds(clientIdList);
        }, threadPoolExecutor);

        //根据 clientId 查询模型配置
        CompletableFuture<List<cn.bugstack.ai.domain.agent.model.valobj.AiClientModelVO>> aiClientModelListFuture = CompletableFuture.supplyAsync(() -> {
            log.info("查询配置数据(ai_client_model) {}", clientIdList);
            return repository.AiClientModelVOByClientIds(clientIdList);
        }, threadPoolExecutor);


        // 根据 clientId 查询 MCP 工具配置
        CompletableFuture<List<cn.bugstack.ai.domain.agent.model.valobj.AiClientToolMcpVO>> aiClientToolMcpListFuture = CompletableFuture.supplyAsync(() -> {
            log.info("查询配置数据(ai_client_tool_mcp) {}", clientIdList);
            return repository.AiClientToolMcpVOByClientIds(clientIdList);
        }, threadPoolExecutor);

        // 根据 clientId 查询系统提示词配置
        CompletableFuture<Map<String, AiClientSystemPromptVO>> aiClientSystemPromptListFuture =
                CompletableFuture.supplyAsync(() -> {
            log.info("查询配置数据(ai_client_system_prompt) {}", clientIdList);
            return repository.queryAiClientSystemPromptMapByClientIds(clientIdList);
        }, threadPoolExecutor);

        // 根据 clientId 获取advisor配置
        CompletableFuture<List<cn.bugstack.ai.domain.agent.model.valobj.AiClientAdvisorVO>> aiClientAdvisorListFuture = CompletableFuture.supplyAsync(() -> {
            log.info("查询配置数据(ai_client_advisor) {}", clientIdList);
            return repository.AiClientAdvisorVOByClientIds(clientIdList);
        }, threadPoolExecutor);

        // 根据 clientId 查询 client 自身基础信息
        CompletableFuture<List<cn.bugstack.ai.domain.agent.model.valobj.AiClientVO>> aiClientListFuture = CompletableFuture.supplyAsync(() -> {
            log.info("查询配置数据(ai_client) {}", clientIdList);
            return repository.AiClientVOByClientIds(clientIdList);
        }, threadPoolExecutor);
        try {
            CompletableFuture.allOf(
                    aiClientApiListFuture,
                    aiClientModelListFuture,
                    aiClientToolMcpListFuture,
                    aiClientSystemPromptListFuture,
                    aiClientAdvisorListFuture,
                    aiClientListFuture
            ).join();
            // 这里非常关键：
            // 必须等待所有异步任务都执行完成，才能继续往下走
            // join() 没执行完，loadData() 不会返回

            dynamicContext.setValue(AiAgentEnumVO.AI_CLIENT_API.getDataName(), aiClientApiListFuture.join());
            // 把 API 查询结果放入上下文

            dynamicContext.setValue(AiAgentEnumVO.AI_CLIENT_MODEL.getDataName(), aiClientModelListFuture.join());
            // 把 model 查询结果放入上下文

            dynamicContext.setValue(AiAgentEnumVO.AI_CLIENT_SYSTEM_PROMPT.getDataName(), aiClientSystemPromptListFuture.join());
            // 把 system prompt 查询结果放入上下文

            dynamicContext.setValue(AiAgentEnumVO.AI_CLIENT_TOOL_MCP.getDataName(), aiClientToolMcpListFuture.join());
            // 把 MCP 工具查询结果放入上下文

            dynamicContext.setValue(AiAgentEnumVO.AI_CLIENT_ADVISOR.getDataName(), aiClientAdvisorListFuture.join());
            // 把 advisor 查询结果放入上下文

            dynamicContext.setValue(AiAgentEnumVO.AI_CLIENT.getDataName(), aiClientListFuture.join());
            // 把 client 自身配置放入上下文

            log.info("上下文写入完成，api={}, model={}, tool={}, prompt={}, advisor={}, client={}",
                    aiClientApiListFuture.join().size(),
                    aiClientModelListFuture.join().size(),
                    aiClientToolMcpListFuture.join().size(),
                    aiClientSystemPromptListFuture.join().size(),
                    aiClientAdvisorListFuture.join().size(),
                    aiClientListFuture.join().size());
            // 建议加这个日志，方便你确认上下文里到底有没有数据

        } catch (Exception e) {
            throw new RuntimeException("加载 AiClient 配置数据失败", e);
        }

    }

}
