package cn.bugstack.ai.domain.agent.service.execute.factory;

import cn.bugstack.ai.domain.agent.model.entity.ExecuteCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.AiAgentClientFlowConfigVO;
import cn.bugstack.ai.domain.agent.service.execute.RootNode;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
/**
 * 执行策略工厂
 *
 * 作用：
 * 1. 暴露规则树入口
 * 2. 定义整个执行过程共享的动态上下文 DynamicContext
 */
@Service
public class DefaultExecuteStrategyFactory {

    /**
     * 规则树执行入口节点
     */
    private final RootNode executeRootNode;

    public DefaultExecuteStrategyFactory(RootNode executeRootNode) {
        this.executeRootNode = executeRootNode;
    }

    /**
     * 返回执行规则树的入口
     */
    public StrategyHandler<ExecuteCommandEntity, DefaultExecuteStrategyFactory.DynamicContext, String> armoryStrategyHandler() {
        return executeRootNode;
    }

    /**
     * 执行上下文
     *
     * 用来在 Step1 ~ Step4 之间共享数据
     */
    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class DynamicContext {

        /**
         * 当前执行步数
         *
         * 初始值从 1 开始
         */
        private int step = 1;

        /**
         * 最大执行步数
         */
        private int maxStep = 1;

        /**
         * 执行历史
         *
         * 用于给分析器/总结器提供上下文
         */
        private StringBuilder executionHistory;

        /**
         * 当前任务
         *
         * 会随着监督结果发生变化
         */
        private String currentTask;

        /**
         * 任务是否完成
         */
        boolean isCompleted = false;

        /**
         * 客户端流程配置
         *
         * key：clientType
         * value：客户端节点配置
         */
        private Map<String, AiAgentClientFlowConfigVO> aiAgentClientFlowConfigVOMap;

        /**
         * 任意共享对象池
         *
         * 用来在节点之间传 analysisResult / executionResult / supervisionResult / finalSummary 等
         */
        private Map<String, Object> dataObjects = new HashMap<>();

        /**
         * 放值
         */
        public <T> void setValue(String key, T value) {
            dataObjects.put(key, value);
        }

        /**
         * 取值
         */
        @SuppressWarnings("unchecked")
        public <T> T getValue(String key) {
            return (T) dataObjects.get(key);
        }
    }
}