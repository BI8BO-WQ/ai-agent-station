package cn.bugstack.ai.domain.agent.service.armory.business.data.impl;

import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.ai.domain.agent.service.armory.business.data.ILoadDataStrategy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;

@Slf4j
@Service

public  class AiClientModelLoadDataStrategy implements ILoadDataStrategy {

    @Resource
    private cn.bugstack.ai.domain.agent.adapter.repository.IAgentRepository repository;
    // 仓储接口

    @Resource
    protected ThreadPoolExecutor threadPoolExecutor;
    // 线程池


    @Override
    public void loadData(ArmoryCommandEntity armoryCommandEntity, cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory.DynamicContext dynamicContext) {
        List<String> modelIdList = armoryCommandEntity.getCommandIdList();
        // 拿到模型ID列表

        CompletableFuture<List<cn.bugstack.ai.domain.agent.model.valobj.AiClientApiVO>> aiClientApiListFuture = CompletableFuture.supplyAsync(() -> {
            log.info("查询配置数据(ai_client_api) {}", modelIdList);
            return repository.queryAiClientApiVOListByModelIds(modelIdList);
            // 根据 modelId 查询其对应的 API 配置
        }, threadPoolExecutor);

        CompletableFuture<List<cn.bugstack.ai.domain.agent.model.valobj.AiClientModelVO>> aiClientModelListFuture = CompletableFuture.supplyAsync(() -> {
            log.info("查询配置数据(ai_client_model) {}", modelIdList);
            return repository.AiClientModelVOByModelIds(modelIdList);
            // 根据 modelId 查询模型本身配置
        }, threadPoolExecutor);

    }
}