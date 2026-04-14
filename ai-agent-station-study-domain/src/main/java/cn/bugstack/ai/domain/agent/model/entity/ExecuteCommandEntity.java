package cn.bugstack.ai.domain.agent.model.entity;


import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;



/**
 * 执行命令实体
 *
 * 这个对象代表“要启动一次 AutoAgent 执行”时的输入参数。
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ExecuteCommandEntity {

    /**
     * 智能体 ID
     *
     * 用来查出这个 Agent 下面绑定了哪些客户端节点
     */
    private String aiAgentId;

    /**
     * 用户原始问题
     *
     * 这是整条执行链的起点
     */
    private String message;

    /**
     * 会话 ID
     *
     * 用于多轮对话记忆隔离
     */
    private String sessionId;

    /**
     * 最大执行步数
     *
     * 防止任务一直循环不结束
     */
    private Integer maxStep;
}