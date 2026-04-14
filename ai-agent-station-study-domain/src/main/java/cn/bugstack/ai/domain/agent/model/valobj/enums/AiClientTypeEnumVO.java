package cn.bugstack.ai.domain.agent.model.valobj.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
/**
 * 客户端类型枚举
 *
 * 这个枚举是规则树执行时的“路由锚点”。
 * 每个步骤节点，不再写死 clientId，而是按类型取 client。
 */
@Getter
@AllArgsConstructor
@NoArgsConstructor
public enum AiClientTypeEnumVO {

    /**
     * 通用客户端
     */
    DEFAULT("DEFAULT", "通用的"),

    /**
     * 第一步：任务分析客户端
     */
    TASK_ANALYZER_CLIENT("TASK_ANALYZER_CLIENT", "任务分析和状态判断"),

    /**
     * 第二步：精准执行客户端
     */
    PRECISION_EXECUTOR_CLIENT("PRECISION_EXECUTOR_CLIENT", "具体任务执行"),

    /**
     * 第三步：质量监督客户端
     */
    QUALITY_SUPERVISOR_CLIENT("QUALITY_SUPERVISOR_CLIENT", "质量检查和优化");

    private String code;
    private String info;
}
