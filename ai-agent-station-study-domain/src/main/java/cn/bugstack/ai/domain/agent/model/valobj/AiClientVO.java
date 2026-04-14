package cn.bugstack.ai.domain.agent.model.valobj;

import cn.bugstack.ai.domain.agent.model.valobj.enums.AiAgentEnumVO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * AI客户端配置，值对象
 *
 * @author xiaofuge bugstack.cn @小傅哥
 * 2025/6/27 18:51
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class AiClientVO {

    /**
     * 客户端ID
     */
    private String clientId;

    /**
     * 客户端名称
     */
    private String clientName;

    /**
     * 描述
     */
    private String description;

    /**
     * 全局唯一模型ID
     */
    private String modelId;

    /**
     * Prompt ID List  当前客户端关联的 promptId 列表
     */
    private List<String> promptIdList;

    /**
     * MCP ID List  // 当前客户端关联的 promptId 列表
     */
    private List<String> mcpIdList;

    /**
     * 顾问ID List // 当前客户端关联的 advisor ID 列表
     */
    private List<String> advisorIdList;

    public String getModelBeanName() {
        return AiAgentEnumVO.AI_CLIENT_MODEL.getBeanName(modelId);
        // 通过 modelId 生成 Spring Bean 名
        // 例如 modelId=2001 -> ai_client_model_2001
    }

    public List<String> getMcpBeanNameList() {
        List<String> mcpBeanNameList = new ArrayList<>();
        // 创建一个新的列表，用来装 MCP 的 Bean 名

        for (String mcpId : mcpIdList) {
            mcpBeanNameList.add(AiAgentEnumVO.AI_CLIENT_TOOL_MCP.getBeanName(mcpId));
            // 把 mcpId 转成 Spring 里的 Bean 名
            // 例如 5003 -> ai_client_tool_mcp_5003
        }

        return mcpBeanNameList;
        // 返回 MCP Bean 名列表
    }

    public List<String> getAdvisorBeanNameList() {
        List<String> advisorBeanNameList = new ArrayList<>();
        // 创建 advisor Bean 名列表

        for (String advisorId : advisorIdList) {
            advisorBeanNameList.add(AiAgentEnumVO.AI_CLIENT_ADVISOR.getBeanName(advisorId));
            // 把 advisorId 转成 Spring Bean 名
            // 例如 7001 -> ai_client_advisor_7001
        }

        return advisorBeanNameList;
        // 返回 advisor Bean 名列表
    }

}
