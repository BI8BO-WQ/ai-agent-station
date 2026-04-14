package cn.bugstack.ai.domain.agent.service.armory.business.data;


import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;

/**
 * 数据加载策略
 * 不管你加载的是client数据，还是model数据，只要你是“数据加载策略”，你就必须实现 loadData(...)。
 *
 */
public interface ILoadDataStrategy {

    void loadData(ArmoryCommandEntity armoryCommandEntity, cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory.DynamicContext dynamicContext);

}

