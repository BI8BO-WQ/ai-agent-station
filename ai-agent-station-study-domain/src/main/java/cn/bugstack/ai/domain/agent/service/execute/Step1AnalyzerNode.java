package cn.bugstack.ai.domain.agent.service.execute;
import cn.bugstack.ai.domain.agent.model.entity.ExecuteCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.AiAgentClientFlowConfigVO;
import cn.bugstack.ai.domain.agent.model.valobj.enums.AiClientTypeEnumVO;
import cn.bugstack.ai.domain.agent.service.execute.factory.DefaultExecuteStrategyFactory;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

/**
 * 第一步：任务分析节点
 *
 * 职责：
 * 1. 让“任务分析客户端”分析当前状态
 * 2. 生成下一步策略
 * 3. 判断任务是否已完成
 */
@Slf4j
@Service("step1AnalyzerNode")
public class Step1AnalyzerNode extends AbstractExecuteSupport {

    @Override
    protected String doApply(ExecuteCommandEntity requestParameter,
                             DefaultExecuteStrategyFactory.DynamicContext dynamicContext) throws Exception {

        log.info("\n🎯 === 执行第 {} 步 ===", dynamicContext.getStep());
        log.info("\n📊 阶段1: 任务状态分析");

        // 1. 构建分析提示词
        String analysisPrompt = String.format("""
                        **原始用户需求:** %s
                        
                        **当前执行步骤:** 第 %d 步 (最大 %d 步)
                        
                        **历史执行记录:**
                        %s
                        
                        **当前任务:** %s
                        
                        请分析当前任务状态，评估执行进度，并制定下一步策略。
                        """,
                requestParameter.getMessage(),
                dynamicContext.getStep(),
                dynamicContext.getMaxStep(),
                !dynamicContext.getExecutionHistory().isEmpty()
                        ? dynamicContext.getExecutionHistory().toString()
                        : "[首次执行]",
                dynamicContext.getCurrentTask()
        );

        // 2. 取出“任务分析客户端”的配置
        AiAgentClientFlowConfigVO aiAgentClientFlowConfigVO =
                dynamicContext.getAiAgentClientFlowConfigVOMap()
                        .get(AiClientTypeEnumVO.TASK_ANALYZER_CLIENT.getCode());

        // 3. 根据 clientId 获取真正的 ChatClient Bean
        ChatClient chatClient = getChatClientByClientId(aiAgentClientFlowConfigVO.getClientId());

        // 4. 调用分析客户端，拿到分析结果
        String analysisResult = chatClient
                .prompt(analysisPrompt)
                .advisors(a -> a
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, requestParameter.getSessionId())
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 1024))
                .call()
                .content();

        // 5. 解析分析结果日志
        assert analysisResult != null;
        parseAnalysisResult(dynamicContext.getStep(), analysisResult);

        // 6. 把分析结果放入上下文，给 Step2 使用
        dynamicContext.setValue("analysisResult", analysisResult);

        // 7. 判断任务是否完成
        if (analysisResult.contains("任务状态: COMPLETED")
                || analysisResult.contains("完成度评估: 100%")) {
            dynamicContext.setCompleted(true);
            log.info("✅ 任务分析显示已完成！");
        }

        // 8. 继续路由
        return router(requestParameter, dynamicContext);
    }

    @Override
    public StrategyHandler<ExecuteCommandEntity, DefaultExecuteStrategyFactory.DynamicContext, String> get(
            ExecuteCommandEntity requestParameter,
            DefaultExecuteStrategyFactory.DynamicContext dynamicContext) {

        // 如果已完成，或者已经超过最大步数，就直接进入总结节点
        if (dynamicContext.isCompleted() || dynamicContext.getStep() > dynamicContext.getMaxStep()) {
            return getBean("step4LogExecutionSummaryNode");
        }

        // 否则进入第二步：精准执行
        return getBean("step2PrecisionExecutorNode");
    }

    /**
     * 解析分析结果
     *
     * 这个方法的作用不是业务判断，
     * 而是把大模型的结构化输出更清楚地打到日志里。
     */
    private void parseAnalysisResult(int step, String analysisResult) {
        log.info("\n📊 === 第 {} 步分析结果 ===", step);

        String[] lines = analysisResult.split("\n");
        String currentSection = "";

        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) continue;

            if (line.contains("任务状态分析:")) {
                currentSection = "status";
                log.info("\n🎯 任务状态分析:");
                continue;
            } else if (line.contains("执行历史评估:")) {
                currentSection = "history";
                log.info("\n📈 执行历史评估:");
                continue;
            } else if (line.contains("下一步策略:")) {
                currentSection = "strategy";
                log.info("\n🚀 下一步策略:");
                continue;
            } else if (line.contains("完成度评估:")) {
                String progress = line.substring(line.indexOf(":") + 1).trim();
                log.info("\n📊 完成度评估: {}", progress);
                continue;
            } else if (line.contains("任务状态:")) {
                String status = line.substring(line.indexOf(":") + 1).trim();
                if ("COMPLETED".equals(status)) {
                    log.info("\n✅ 任务状态: 已完成");
                } else {
                    log.info("\n🔄 任务状态: 继续执行");
                }
                continue;
            }

            switch (currentSection) {
                case "status" -> log.info("   📋 {}", line);
                case "history" -> log.info("   📊 {}", line);
                case "strategy" -> log.info("   🎯 {}", line);
                default -> log.info("   📝 {}", line);
            }
        }
    }
}
