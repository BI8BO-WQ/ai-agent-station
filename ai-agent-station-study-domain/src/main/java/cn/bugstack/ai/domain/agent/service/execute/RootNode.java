package cn.bugstack.ai.domain.agent.service.execute;

import cn.bugstack.ai.domain.agent.model.entity.ExecuteCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.AiAgentClientFlowConfigVO;
import cn.bugstack.ai.domain.agent.service.execute.factory.DefaultExecuteStrategyFactory;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 执行根节点
 *
 * 职责：
 * 1. 打印入口日志
 * 2. 查询这个 Agent 对应的客户端流程配置
 * 3. 初始化上下文
 * 4. 把控制权交给 Step1AnalyzerNode
 */
@Slf4j
@Service("executeRootNode")
public class RootNode extends AbstractExecuteSupport {

    @Resource
    private Step1AnalyzerNode step1AnalyzerNode;

    @Override
    protected String doApply(ExecuteCommandEntity requestParameter,
                             DefaultExecuteStrategyFactory.DynamicContext dynamicContext) throws Exception {

        log.info("=== 动态多轮执行测试开始 ====");
        log.info("用户输入: {}", requestParameter.getMessage());
        log.info("最大执行步数: {}", requestParameter.getMaxStep());
        log.info("会话ID: {}", requestParameter.getSessionId());

        // 1. 查询这个 Agent 下配置的客户端流程节点
        Map<String, AiAgentClientFlowConfigVO> aiAgentClientFlowConfigVOMap =
                repository.queryAiAgentClientFlowConfig(requestParameter.getAiAgentId());

        // 2. 初始化上下文里的客户端配置
        dynamicContext.setAiAgentClientFlowConfigVOMap(aiAgentClientFlowConfigVOMap);

        // 3. 初始化执行历史
        dynamicContext.setExecutionHistory(new StringBuilder());

        // 4. 初始当前任务 = 用户原始问题
        dynamicContext.setCurrentTask(requestParameter.getMessage());

        // 5. 设置最大步数
        dynamicContext.setMaxStep(requestParameter.getMaxStep());

        // 6. 路由到下一个节点
        return router(requestParameter, dynamicContext);
    }

    @Override
    public StrategyHandler<ExecuteCommandEntity, DefaultExecuteStrategyFactory.DynamicContext, String> get(
            ExecuteCommandEntity requestParameter,
            DefaultExecuteStrategyFactory.DynamicContext dynamicContext) {
        return step1AnalyzerNode;
    }
}
