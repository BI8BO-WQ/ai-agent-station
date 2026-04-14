package cn.bugstack.ai.domain.agent.model.valobj.enums;


import cn.bugstack.ai.domain.agent.model.valobj.AiClientAdvisorVO;
import cn.bugstack.ai.domain.agent.service.armory.factory.element.RagAnswerAdvisor;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.ai.chat.client.advisor.PromptChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;



import java.util.HashMap;
import java.util.Map;

/**
 * 顾问类型枚举
 */
@Getter//顾问类型枚举
@AllArgsConstructor//构造有参构造器
@NoArgsConstructor//构造无参构造器
public enum AiClientAdvisorTypeEnumVO {
    // 第一种顾问：ChatMemory
    // code = "ChatMemory"   info = "上下文记忆（内存模式）
    CHAT_MEMORY("ChatMemory", "上下文记忆（内存模式）") {
        @Override
        public Advisor createAdvisor(AiClientAdvisorVO aiClientAdvisorVO, VectorStore vectorStore) {
            // 这里重写抽象方法，负责创建 ChatMemory 类型的 Advisor

            // 从数据库映射出来的 AiClientAdvisorVO 中，取出 chatMemory 配置
            AiClientAdvisorVO.ChatMemory chatMemory = aiClientAdvisorVO.getChatMemory();

            // 创建并返回一个 PromptChatMemoryAdvisor
            // 作用：让 ChatClient 具备“上下文记忆”能力
            return PromptChatMemoryAdvisor.builder(
                    MessageWindowChatMemory.builder()
                            .maxMessages(chatMemory.getMaxMessages())
                            .build()
            ).build();
        }
    },

    // 第二种顾问：RAG
    // code = "RagAnswer"
    // info = "知识库"
    RAG_ANSWER("RagAnswer", "知识库") {
        @Override
        public Advisor createAdvisor(AiClientAdvisorVO aiClientAdvisorVO, VectorStore vectorStore) {
            AiClientAdvisorVO.RagAnswer ragAnswer = aiClientAdvisorVO.getRagAnswer();

            // 创建并返回一个 RagAnswerAdvisor
            // 作用：让 ChatClient 在回答前先去向量库检索知识
            return new RagAnswerAdvisor(vectorStore, SearchRequest.builder()
                    .topK(ragAnswer.getTopK())
                    .filterExpression(ragAnswer.getFilterExpression())
                    .build());
        }
    };

    // 顾问类型编码
    // 比如 "ChatMemory" / "RagAnswer"
    private String code;
    // 顾问类型说明文字
    private String info;

    // 静态Map缓存，用于快速查找
    // key = code  value = 枚举对象
    private static final Map<String, AiClientAdvisorTypeEnumVO> CODE_MAP = new HashMap<>();

    // 静态初始化块，在类加载时初始化Map
    //类加载时执行一次，把所有枚举值放进 Map
    static {
        for (AiClientAdvisorTypeEnumVO enumVO : values()) {
            CODE_MAP.put(enumVO.getCode(), enumVO);
        }
    }

    /**
     * 策略方法：创建顾问对象
     * @param aiClientAdvisorVO 顾问配置对象
     * @param vectorStore 向量存储
     * @return 顾问对象
     */
    //抽象方法
    // 每种枚举都必须实现自己的 Advisor 创建逻辑
    // 这就是“策略模式”的核心
    public abstract Advisor createAdvisor(AiClientAdvisorVO aiClientAdvisorVO, VectorStore vectorStore);

    /**
     * 根据code获取枚举
     * @param code 编码
     * @return 枚举对象
     */
    public static AiClientAdvisorTypeEnumVO getByCode(String code) {
        AiClientAdvisorTypeEnumVO enumVO = CODE_MAP.get(code);
        if (enumVO == null) {
            throw new RuntimeException("err! advisorType " + code + " not exist!");
        }
        return enumVO;
    }




}
