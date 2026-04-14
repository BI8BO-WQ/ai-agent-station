package cn.bugstack.ai.domain.agent.service.armory.factory.element;

import com.alibaba.fastjson.JSON;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionTextParser;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class RagAnswerAdvisor implements BaseAdvisor {
 // 定义一个自定义 Advisor，继承 BaseAdvisor
 // Advisor 的作用：在 ChatClient 真正调用模型前后，插入增强逻辑
 // 这个类的增强逻辑就是：先做 RAG 检索，再把检索结果注入到 prompt 中

 private final VectorStore vectorStore;
 // 向量数据库/向量存储对象
 // 用来根据用户问题做相似度检索，找出相关文档

 private final SearchRequest searchRequest;
 // 检索请求模板
 // 里面通常包含 topK、filterExpression 等默认检索参数

 private final String userTextAdvise;
 // 固定的“增强提示词模板”
 // 它会拼接到用户原问题后面，告诉大模型：
 // “下面给你一些上下文，请只根据这些上下文回答，不要乱编”

 public RagAnswerAdvisor(VectorStore vectorStore, SearchRequest searchRequest) {
     // 构造方法：初始化这个 Advisor 时，需要传入向量库和默认检索参数

     this.vectorStore = vectorStore;
     // 保存向量库对象，后面 before() 阶段要用它检索文档

     this.searchRequest = searchRequest;
     // 保存默认检索请求模板

     this.userTextAdvise =
             "\nContext information is below, surrounded by ---------------------\n\n" +
                     "---------------------\n" +
                     "{question_answer_context}\n" +
                     "---------------------\n\n" +
                     "Given the context and provided history information and not prior knowledge,\n" +
                     "reply to the user comment. If the answer is not in the context, inform\nthe user that you can't answer the question.\n";
     // 这段字符串是“附加说明模板”
     // 其中 {question_answer_context} 是占位符，后面会被替换为检索到的文档内容

     // 这段提示词的核心意思：
     // 1. 下面会提供上下文
     // 2. 你必须结合上下文和历史信息回答
     // 3. 不要使用你自己的先验知识胡乱补充
     // 4. 如果上下文里没有答案，就明确说答不了
 }

 @Override
 public ChatClientRequest before(ChatClientRequest chatClientRequest, AdvisorChain advisorChain) {
     // before()：在真正调用大模型之前执行
     // 这里是 RAG 的核心入口

     HashMap<String, Object> context = new HashMap(chatClientRequest.context());
     // 先把原始上下文复制一份出来
     // chatClientRequest.context() 里可能已经有一些上下文参数
     // 这里复制一份是为了后面往里面追加检索结果等信息

     String userText = chatClientRequest.prompt().getUserMessage().getText();
     // 取出用户原始输入的文本
     // 比如用户问：“这个项目里的 advisor 是干什么的？”

     String advisedUserText = userText + System.lineSeparator() + this.userTextAdvise;
     // 把“用户原问题” + “增强提示模板”拼起来
     // 最终变成一个更完整的 prompt
     // 后面会把检索出来的上下文塞到模板里的 {question_answer_context} 位置

     String query = (new PromptTemplate(userText)).render();
     // 用用户原始问题生成检索查询字符串
     // 这里实际上等价于把原问题直接作为检索 query
     // 之所以用 PromptTemplate.render()，是保留模板化扩展能力
     // 当前代码里 userText 本身没有占位符，所以 render 后基本还是原问题

     SearchRequest searchRequestToUse = SearchRequest.from(this.searchRequest)
             .query(query)
             .filterExpression(this.doGetFilterExpression(context))
             .build();
     // 基于默认 searchRequest 复制出一个新的检索请求
     // 然后设置：
     // 1. query：当前用户问题
     // 2. filterExpression：动态过滤条件
     //
     // 这里的过滤条件优先从 context 中取 qa_filter_expression
     // 如果 context 没传，就退回到默认 searchRequest 里的 filterExpression

     List<Document> documents = this.vectorStore.similaritySearch(searchRequestToUse);
     // 去向量库里做相似度检索
     // 返回和当前问题最相关的一批文档

     context.put("qa_retrieved_documents", documents);
     // 把检索结果放进上下文
     // 这样后面 after() 阶段或外部调用者都能拿到“本次命中了哪些文档”

     String documentContext = documents.stream()
             .map(Document::getText)
             .collect(Collectors.joining(System.lineSeparator()));
     // 把检索出来的多个 Document 的正文拼接成一个大字符串
     // 每篇文档之间用换行分隔
     // 这个字符串就是后面真正喂给大模型的“知识上下文”

     Map<String, Object> advisedUserParams = new HashMap(chatClientRequest.context());
     // 再复制一份 context 参数
     // 这里的设计意图是：单独组织“要传给 Prompt 模板的参数”

     advisedUserParams.put("question_answer_context", documentContext);
     // 把拼接好的文档上下文放到 question_answer_context 这个 key 里
     // 它正好对应前面 userTextAdvise 模板中的占位符 {question_answer_context}

     return ChatClientRequest.builder()
             .prompt(
                     Prompt.builder()
                             .messages(
                                     new UserMessage(advisedUserText),
                                     new AssistantMessage(JSON.toJSONString(advisedUserParams))
                             )
                             .build()
             )
             .context(advisedUserParams)
             .build();
     // 重新构造一个新的 ChatClientRequest 返回
     //
     // 这里做了两件事：
     // 1. prompt 被替换成新的 Prompt
     //    - UserMessage：是“原问题 + 增强模板”
     //    - AssistantMessage：把参数序列化成 JSON 放进去
     //
     // 2. context 也替换成新的 advisedUserParams
     //
     // 这段设计有点“非标准”，但目的很明确：
     // 就是把检索到的上下文强行塞进这次模型调用里
 }

 @Override
 public ChatClientResponse after(ChatClientResponse chatClientResponse, AdvisorChain advisorChain) {
     // after()：在模型回答之后执行
     // 这里不改变回答内容本身，而是把检索信息附加回响应

     ChatResponse.Builder chatResponseBuilder =
             ChatResponse.builder().from(chatClientResponse.chatResponse());
     // 基于原始 ChatResponse 创建一个新的 builder
     // 相当于“复制一份原来的响应，再往里面补 metadata”

     chatResponseBuilder.metadata(
             "qa_retrieved_documents",
             chatClientResponse.context().get("qa_retrieved_documents")
     );
     // 把 before() 阶段检索到的文档，挂到响应 metadata 上
     // 这样外部就能看到：这次回答参考了哪些文档

     ChatResponse chatResponse = chatResponseBuilder.build();
     // 构建出新的 ChatResponse

     return ChatClientResponse.builder()
             .chatResponse(chatResponse)
             .context(chatClientResponse.context())
             .build();
     // 返回新的 ChatClientResponse
     // response 本体是新的（多了 metadata）
     // context 继续沿用原来的
 }

 @Override
 public ChatClientResponse adviseCall(ChatClientRequest chatClientRequest, CallAdvisorChain callAdvisorChain) {
     // adviseCall()：同步调用场景下的主入口
     // 大多数 call() 模式都会走这里

     ChatClientResponse chatClientResponse =
             callAdvisorChain.nextCall(this.before(chatClientRequest, callAdvisorChain));
     // 先执行 before()：
     // - 检索知识库
     // - 组装增强后的 request
     //
     // 再把增强后的 request 交给链条中的下一个环节继续执行
     // 最终得到模型返回结果

     return this.after(chatClientResponse, callAdvisorChain);
     // 模型返回后，再执行 after()
     // 给响应补充 metadata，然后返回最终结果
 }

 @Override
 public Flux<ChatClientResponse> adviseStream(ChatClientRequest chatClientRequest, StreamAdvisorChain streamAdvisorChain) {
     // 流式调用入口
     // 当前这里没有自定义实现，直接使用 BaseAdvisor 默认实现

     return BaseAdvisor.super.adviseStream(chatClientRequest, streamAdvisorChain);
 }

 @Override
 public int getOrder() {
     // Advisor 执行顺序
     // 数字越小，通常越早执行
     // 这里返回 0，表示优先级比较高

     return 0;
 }

 @Override
 public String getName() {
     // 返回当前 Advisor 的名字
     // 默认用类名即可

     return this.getClass().getSimpleName();
 }

 protected Filter.Expression doGetFilterExpression(Map<String, Object> context) {
     // 根据上下文动态决定检索过滤条件

     return context.containsKey("qa_filter_expression")
             && StringUtils.hasText(context.get("qa_filter_expression").toString())
             ? (new FilterExpressionTextParser()).parse(context.get("qa_filter_expression").toString())
             : this.searchRequest.getFilterExpression();
     // 逻辑是：
     //
     // 如果 context 里传了 qa_filter_expression，并且不为空：
     //    就优先使用这个动态过滤条件
     //
     // 否则：
     //    使用构造函数传入的默认 searchRequest 里的 filterExpression
     //
     // 这样就实现了：
     // “既支持默认过滤，也支持每次调用时动态指定过滤条件”
        }
}

