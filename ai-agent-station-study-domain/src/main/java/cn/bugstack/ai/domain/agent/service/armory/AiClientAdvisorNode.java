package cn.bugstack.ai.domain.agent.service.armory;

import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.enums.AiAgentEnumVO;
import cn.bugstack.ai.domain.agent.model.valobj.enums.AiClientAdvisorTypeEnumVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientAdvisorVO;
import cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
public class AiClientAdvisorNode extends AbstractArmorySupport {
    // 继承 AbstractArmorySupport：继承通用节点能力、registerBean/getBean 等公共方法

    @Resource
    private VectorStore vectorStore;
    // 注入向量存储
    // 只有 RAG 类型 Advisor 会用到它

    @Resource
    private AiClientNode aiClientNode;
    // 注入下一个节点：AiClientNode
    // 当前节点处理完 Advisor 之后，就继续去构建 ChatClient

    @Override
    protected String doApply(ArmoryCommandEntity requestParameter,
                             DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        // 节点核心执行方法
        // 当前节点真正的“干活”逻辑写在这里

        log.info("Ai Agent 构建节点，Advisor 顾问角色{}", JSON.toJSONString(requestParameter));
        // 打印当前节点执行日志，方便调试整条装配链

        List<AiClientAdvisorVO> aiClientAdvisorList = dynamicContext.getValue(dataName());
        // 从上下文中取出 advisor 配置数据
        // dataName() 会返回 AI_CLIENT_ADVISOR 对应的数据 key

        if (aiClientAdvisorList == null || aiClientAdvisorList.isEmpty()) {
            log.warn("没有需要被初始化的 ai client advisor");
            return router(requestParameter, dynamicContext);
            // 如果没有 advisor 数据，不报错
            // 直接继续往后路由，让客户端节点还能继续执行
        }

        for (AiClientAdvisorVO aiClientAdvisorVO : aiClientAdvisorList) {
            // 遍历所有 advisor 配置

            Advisor advisor = createAdvisor(aiClientAdvisorVO);
            // 把一条 advisor 配置，转换成一个真正的 Advisor 对象

            registerBean(beanName(aiClientAdvisorVO.getAdvisorId()), Advisor.class, advisor);
            // 把创建出来的 Advisor 注册到 Spring 容器
            // beanName 例如：ai_client_advisor_7001
        }

        return router(requestParameter, dynamicContext);
        // 当前节点执行完后，继续路由到下一个节点
    }

    @Override
    public StrategyHandler<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> get(
            ArmoryCommandEntity requestParameter,
            DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        return aiClientNode;
        // 当前节点的下一个节点是 AiClientNode
    }

    protected String beanName(String beanId) {
        return AiAgentEnumVO.AI_CLIENT_ADVISOR.getBeanName(beanId);
        // 当前节点注册 Bean 的名称规则
        // 比如 advisorId=7001 -> ai_client_advisor_7001
    }

    @Override
    protected String dataName() {
        return AiAgentEnumVO.AI_CLIENT_ADVISOR.getDataName();
        // 当前节点从上下文取数据时使用的 key
        // 比如 ai_client_advisor_data_list
    }

    private Advisor createAdvisor(AiClientAdvisorVO aiClientAdvisorVO) {
        String advisorType = aiClientAdvisorVO.getAdvisorType();
        // 取出当前 advisor 的类型编码
        // 例如 ChatMemory / RagAnswer

        AiClientAdvisorTypeEnumVO advisorTypeEnum = AiClientAdvisorTypeEnumVO.getByCode(advisorType);
        // 先根据 code 找到对应的策略枚举

        return advisorTypeEnum.createAdvisor(aiClientAdvisorVO, vectorStore);
        // 再通过策略枚举创建真正的 Advisor
        // 这一步就把 if-else 替换成了策略分发
    }
}