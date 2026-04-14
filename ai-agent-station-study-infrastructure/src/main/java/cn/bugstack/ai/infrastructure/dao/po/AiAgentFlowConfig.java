package cn.bugstack.ai.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 智能体-客户端关联表
 * @author bugstack虫洞栈
 * @description 智能体-客户端关联表 PO 对象
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class AiAgentFlowConfig {

    /**
     * 主键ID
     */
    private Long id;

    /**
     * 智能体ID
     */
    private String agentId;

    /**
     * 客户端ID
     */
    private String clientId;
    /**
     * 客户端名称

     */
    private String clientName;

    /**
     * 客户端类型
     *
     * 这是这一节最关键的字段：
     * 比如 TASK_ANALYZER_CLIENT / PRECISION_EXECUTOR_CLIENT / QUALITY_SUPERVISOR_CLIENT
     *
     * 后续规则树节点就是靠这个字段，去取对应的 ChatClient
     */
    private String clientType;

    /**
     * 序列号(执行顺序)
     */
    private Integer sequence;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

}