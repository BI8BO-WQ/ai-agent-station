package cn.bugstack.ai.config;

import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class AiAgentConfig {
    /**
     * 创建 PostgreSQL 向量存储 Bean，用于 RAG 知识检索
     * -- 删除旧的表（如果存在）
     * DROP TABLE IF EXISTS public.vector_store_openai;
     * <p>
     * -- 创建新的表，使用UUID作为主键
     * CREATE TABLE public.vector_store_openai (
     *   id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
     *   content TEXT NOT NULL,
     *   metadata JSONB,
     *   embedding VECTOR(1536)
     * );
     * <p>
     * SELECT * FROM vector_store_openai
     * @param baseUrl OpenAI API 基础地址，从配置文件注入
     * @param apiKey OpenAI API 密钥，从配置文件注入
     * @param jdbcTemplate PostgreSQL 数据库 JDBC 模板，使用限定符 pgVectorJdbcTemplate 注入
     * @return PgVectorStore 向量存储实例，支持基于 OpenAI 嵌入模型的向量相似度搜索
     */
    @Bean("vectorStore")
    public PgVectorStore pgVectorStore(@Value("${spring.ai.openai.base-url}") String baseUrl,
                                       @Value("${spring.ai.openai.api-key}") String apiKey,
                                       @Qualifier("pgVectorJdbcTemplate") JdbcTemplate jdbcTemplate) {

        OpenAiApi openAiApi = OpenAiApi.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .build();// 创建 OpenAI API 实例

        OpenAiEmbeddingModel embeddingModel = new OpenAiEmbeddingModel(openAiApi);// 创建 OpenAI 嵌入模型实例
        return PgVectorStore.builder(jdbcTemplate, embeddingModel)
                .vectorTableName("vector_store")
                .build();// 创建 PostgreSQL 向量存储实例
    }

    /**
     * 创建文本分词器 Bean，用于将长文档切分为适合向量化的文本块
     * 使用默认的 token 数量和重叠策略进行文本分割
     *
     * @return TokenTextSplitter 文本分词器实例
     */
    @Bean
    public TokenTextSplitter tokenTextSplitter() {
        return new TokenTextSplitter();// 创建文本分词器实例
    }

}

