package cn.bugstack.ai.domain.agent.service.armory;

import cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory;
import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.ai.domain.agent.service.armory.business.data.ILoadDataStrategy;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

/**
 * 规则树入口节点,真正负责“根据命令类型选择对应策略”。
 */
@Slf4j
@Service
public class RootNode extends AbstractArmorySupport {

    //Spring 会把所有实现了 ILoadDataStrategy 的 Bean 自动注入到这个 Map 里
    // key = Bean 名称（例如 aiClientLoadDataStrategy）
    // value = 对应的策略实现类对象
    private final Map<String, ILoadDataStrategy> loadDataStrategyMap;

    // 注入下一个节点：API 构建节点
    // 这意味着 RootNode 执行完后，会继续流转到 AiClientApiNode
    @Resource
    private AiClientApiNode aiClientApiNode;

    // 有参构造器
    public RootNode(Map<String, ILoadDataStrategy> loadDataStrategyMap) {
        this.loadDataStrategyMap = loadDataStrategyMap;
    }

    /**
     * 这里是 RootNode 的核心逻辑：通过策略加载数据
     */
    @Override
    protected void multiThread(ArmoryCommandEntity requestParameter,
                               cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory.DynamicContext dynamicContext)
                                throws ExecutionException, InterruptedException, TimeoutException {
        //加载数据
        ILoadDataStrategy loadDataStrategy = loadDataStrategyMap.get(requestParameter.getLoadDataStrategy());
        // 根据 commandType 得到的策略名，从 Map 中取出真正的策略类
        // 例如 commandType = client
        // getLoadDataStrategy() -> aiClientLoadDataStrategy
        // 最终拿到 AiClientLoadDataStrategy Bean
        loadDataStrategy.loadData(requestParameter, dynamicContext);
        // 执行数据加载策略
        // 把当前请求对应的 api/model/tool/prompt/advisor/client 数据加载出来
        // 并放进 dynamicContext


    }

    @Override
    protected String doApply(ArmoryCommandEntity requestParameter, cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        log.info("Ai Agent 构建，数据加载节点 {}", JSON.toJSONString(requestParameter));
        return router(requestParameter, dynamicContext);
        // // 当前节点执行完后，交给框架继续路由到下一个节点
    }

    @Override
    public StrategyHandler<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> get(ArmoryCommandEntity armoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        // 指定 RootNode 的下一个节点是 AiClientApiNode
        return aiClientApiNode;
    }

}
