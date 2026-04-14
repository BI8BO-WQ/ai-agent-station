package cn.bugstack.ai.domain.agent.adapter.repository;

import cn.bugstack.ai.domain.agent.model.valobj.AiAgentClientFlowConfigVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientAdvisorVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientSystemPromptVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientVO;

import java.util.List;
import java.util.Map;

/**
 * AiAgent 仓储接口
 *
 */
public interface IAgentRepository {

    List<cn.bugstack.ai.domain.agent.model.valobj.AiClientApiVO> queryAiClientApiVOListByClientIds(List<String> clientIdList);

    List<cn.bugstack.ai.domain.agent.model.valobj.AiClientModelVO> AiClientModelVOByClientIds(List<String> clientIdList);

    List<cn.bugstack.ai.domain.agent.model.valobj.AiClientToolMcpVO> AiClientToolMcpVOByClientIds(List<String> clientIdList);

    // 根据 clientId 查询系统提示词列表
    // 这是旧的 List 结构
    List<cn.bugstack.ai.domain.agent.model.valobj.AiClientSystemPromptVO> AiClientSystemPromptVOByClientIds(List<String> clientIdList);

    // 根据 clientId 查询 advisor 配置列表
    List<cn.bugstack.ai.domain.agent.model.valobj.AiClientAdvisorVO> AiClientAdvisorVOByClientIds(List<String> clientIdList);

    // 根据 clientId 查询客户端本身配置
    List<cn.bugstack.ai.domain.agent.model.valobj.AiClientVO> AiClientVOByClientIds(List<String> clientIdList);

    List<cn.bugstack.ai.domain.agent.model.valobj.AiClientApiVO> queryAiClientApiVOListByModelIds(List<String> modelIdList);

    List<cn.bugstack.ai.domain.agent.model.valobj.AiClientModelVO> AiClientModelVOByModelIds(List<String> modelIdList);


    // 根据 clientId 查询系统提示词，并返回 Map 结构
    // key = promptId   value = 对应的 AiClientSystemPromptVO
    // 这是为了让 AiClientNode 构建时能通过 promptId 直接查到 prompt 内容
    Map<String, AiClientSystemPromptVO> queryAiClientSystemPromptMapByClientIds(List<String> clientIdList);

    /**
     * 根据智能体 ID 查询这个 Agent 下配置的客户端流程节点
     *
     * 返回结果的 key 是 clientType，
     * value 是该类型客户端的配置对象。
     */
    Map<String, AiAgentClientFlowConfigVO> queryAiAgentClientFlowConfig(String aiAgentId);






}
