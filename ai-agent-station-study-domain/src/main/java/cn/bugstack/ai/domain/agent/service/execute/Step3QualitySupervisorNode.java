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
 * 第三步：质量监督节点
 *
 * 职责：
 * 1. 对执行结果进行质量检查
 * 2. 决定任务是否通过
 * 3. 更新 currentTask / isCompleted / step
 * 4. 决定是回到 Step1 继续循环，还是进入总结
 */
@Slf4j
@Service("step3QualitySupervisorNode")
public class Step3QualitySupervisorNode extends AbstractExecuteSupport {

    @Override
    protected String doApply(ExecuteCommandEntity requestParameter,
                             DefaultExecuteStrategyFactory.DynamicContext dynamicContext) throws Exception {

        log.info("\n🔍 阶段3: 质量监督检查");

        // 1. 读取上一步执行结果
        String executionResult = dynamicContext.getValue("executionResult");

        if (executionResult == null || executionResult.trim().isEmpty()) {
            log.warn("⚠️ 执行结果为空，跳过质量监督");
            return "质量监督跳过";
        }

        // 2. 构造监督提示词
        String supervisionPrompt = String.format("""
                **用户原始需求:** %s
                
                **执行结果:** %s
                
                **监督要求:** 请评估执行结果的质量，识别问题，并提供改进建议。
                
                **输出格式:**
                质量评估: [对执行结果的整体评估]
                问题识别: [发现的问题和不足]
                改进建议: [具体的改进建议]
                质量评分: [1-10分的质量评分]
                是否通过: [PASS/FAIL/OPTIMIZE]
                """, requestParameter.getMessage(), executionResult);

        // 3. 获取“质量监督客户端”
        AiAgentClientFlowConfigVO aiAgentClientFlowConfigVO =
                dynamicContext.getAiAgentClientFlowConfigVOMap()
                        .get(AiClientTypeEnumVO.QUALITY_SUPERVISOR_CLIENT.getCode());

        ChatClient chatClient = getChatClientByClientId(aiAgentClientFlowConfigVO.getClientId());

        // 4. 调用监督客户端
        String supervisionResult = chatClient
                .prompt(supervisionPrompt)
                .advisors(a -> a
                        .param(CHAT_MEMORY_CONVERSATION_ID_KEY, requestParameter.getSessionId())
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 1024))
                .call()
                .content();

        // 5. 解析监督结果
        parseSupervisionResult(dynamicContext.getStep(), supervisionResult);

        // 6. 写入上下文
        dynamicContext.setValue("supervisionResult", supervisionResult);

        // 7. 根据监督结果决定后续动作
        if (supervisionResult.contains("是否通过: FAIL")) {
            log.info("❌ 质量检查未通过，需要重新执行");
            dynamicContext.setCurrentTask("根据质量监督的建议重新执行任务");
        } else if (supervisionResult.contains("是否通过: OPTIMIZE")) {
            log.info("🔧 质量检查建议优化，继续改进");
            dynamicContext.setCurrentTask("根据质量监督的建议优化执行结果");
        } else {
            log.info("✅ 质量检查通过");
            dynamicContext.setCompleted(true);
        }

        // 8. 补全执行历史
        String stepSummary = String.format("""
                === 第 %d 步完整记录 ===
                【分析阶段】%s
                【执行阶段】%s
                【监督阶段】%s
                """,
                dynamicContext.getStep(),
                dynamicContext.getValue("analysisResult"),
                executionResult,
                supervisionResult);

        dynamicContext.getExecutionHistory().append(stepSummary);

        // 9. 执行轮次 +1
        dynamicContext.setStep(dynamicContext.getStep() + 1);

        // 10. 继续路由
        return router(requestParameter, dynamicContext);
    }

    @Override
    public StrategyHandler<ExecuteCommandEntity, DefaultExecuteStrategyFactory.DynamicContext, String> get(
            ExecuteCommandEntity requestParameter,
            DefaultExecuteStrategyFactory.DynamicContext dynamicContext) {

        // 完成或超步数 -> 总结
        if (dynamicContext.isCompleted() || dynamicContext.getStep() > dynamicContext.getMaxStep()) {
            return getBean("step4LogExecutionSummaryNode");
        }

        // 否则回到 Step1，开始下一轮
        return getBean("step1AnalyzerNode");
    }

    /**
     * 解析监督结果日志
     */
    private void parseSupervisionResult(int step, String supervisionResult) {
        log.info("\n🔍 === 第 {} 步监督结果 ===", step);

        String[] lines = supervisionResult.split("\n");
        String currentSection = "";

        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) continue;

            if (line.contains("质量评估:")) {
                currentSection = "assessment";
                log.info("\n📊 质量评估:");
                continue;
            } else if (line.contains("问题识别:")) {
                currentSection = "issues";
                log.info("\n⚠️ 问题识别:");
                continue;
            } else if (line.contains("改进建议:")) {
                currentSection = "suggestions";
                log.info("\n💡 改进建议:");
                continue;
            } else if (line.contains("质量评分:")) {
                String score = line.substring(line.indexOf(":") + 1).trim();
                log.info("\n📊 质量评分: {}", score);
                continue;
            } else if (line.contains("是否通过:")) {
                String status = line.substring(line.indexOf(":") + 1).trim();
                if ("PASS".equals(status)) {
                    log.info("\n✅ 检查结果: 通过");
                } else if ("FAIL".equals(status)) {
                    log.info("\n❌ 检查结果: 未通过");
                } else {
                    log.info("\n🔧 检查结果: 需要优化");
                }
                continue;
            }

            switch (currentSection) {
                case "assessment" -> log.info("   📋 {}", line);
                case "issues" -> log.info("   ⚠️ {}", line);
                case "suggestions" -> log.info("   💡 {}", line);
                default -> log.info("   📝 {}", line);
            }
        }
    }
}