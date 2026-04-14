package cn.bugstack.ai.test.spring.ai;

import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.SystemPromptTemplate;
import org.springframework.ai.document.Document;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;

@Slf4j //自动生成log日志对象
@RunWith(SpringRunner.class) //spring 的测试运行器
@SpringBootTest//启动spring boot项目环境
public class OpenAiTest {

    @Value("classpath:data/dog.png")
    private Resource imageResource;//读取图片资源
    @Autowired
    private OpenAiChatModel openAiChatModel;//自动注入大模型聊天

    @Value("classpath:data/file.txt")  //读取文本资源
    private Resource textResource;

    @Value("classpath:data/article-prompt-words.txt")
    private Resource articlePromptWordsResource;//读取文章提示词

    @Autowired
    private PgVectorStore pgVectorStore;//自动注入PgVectorStore， SpringAI操作pgvector 向量库的客户端
    // 实现RAG知识库检索
    private final TokenTextSplitter tokenTextSplitter = new TokenTextSplitter();//Token文本分割器，用于将长文档按照Token数量进行智能切分

    /**
     * 直接调用模型，简答回答问题
     */
    @Test
    public void test_call() {
        //Prompt 就是对话请求封装体对象，包含对话内容 + 模型参数
        ChatResponse response = openAiChatModel.call(new Prompt(
                "1+1",
                OpenAiChatOptions.builder()
                        .model("gpt-4o")
                        .build()));
        log.info("测试结果(call):{}", JSON.toJSONString(response));
        log.info("模型文本结果: {}", response.getResult().getOutput().getText());
    }


    @Test
    public void test_call_images() {
        //构建出一个“带图片的用户消息”
        //用户输入文本内容,指定图片的 MIME类型，这里是 image/png,把前面注入的图片资源作为输入数据
        UserMessage userMessage = UserMessage.builder()
                .text("请描述这张图片的主要内容，并说明图中物品的可能用途。")
                .media(org.springframework.ai.content.Media.builder()
                        .mimeType(MimeType.valueOf(MimeTypeUtils.IMAGE_PNG_VALUE))
                        .data(imageResource)
                        .build())
                .build();
        ChatResponse response = openAiChatModel.call(new Prompt(
                userMessage,
                OpenAiChatOptions.builder()
                        .model("gpt-4o")
                        .build()));
        log.info("测试结果(images):{}", JSON.toJSONString(response));
    }

    /**
     * 流式输出测试，一边生成一边返回
     */
    @Test
    public void test_stream() throws InterruptedException {
        CountDownLatch countDownLatch = new CountDownLatch(1);//倒计时锁
        //阻塞主线程,防止流没输出完就结束了
        Flux<ChatResponse> stream = openAiChatModel.stream(new Prompt(  //Flux是Reactor里的异步流对象
                "1+1",
                OpenAiChatOptions.builder().model("gpt-4o").build()));

        stream.subscribe(chatResponse -> {                                  //subscribe 监听
                    AssistantMessage output = chatResponse.getResult().getOutput();
                    // 从ChatResponse 中取出模型当前这一段的输出内容
                    log.info("测试结果(call):{}", JSON.toJSONString(output));
                    // 打印当前片段
                },
                Throwable::printStackTrace,                 // 如果流式过程报错，就打印异常堆栈
                () -> {
                    // 当流式输出全部结束时，会执行这个回调
                    countDownLatch.countDown();             // 将倒计时减1，通知主线程“流结束了，可以继续往下走了”
                    log.info("测试结果(stream): done!");        // 打印完成日志
                }
        );
        countDownLatch.await();                             //阻塞当前线程，直到上面的 countDown() 被调用
    }




    /**
     * 知识库上传，流程：读取文档-切分文档-给文档加metadata-存入向量库
     */
    @Test
    public void upload() {
        //读取文档
        //Apache Tika可以用TikaDocumentReader读取txt、pdf、docx文档内容
        TikaDocumentReader reader = new TikaDocumentReader(articlePromptWordsResource);
        //转换成SpringAi里的文档对象
        List<Document> documents = reader.get();
        //切分文档
        List<Document> documentSplitterList = tokenTextSplitter.apply(documents);
        //加metadata标签 :knowledge=article-prompt-words
        documentSplitterList.forEach(doc -> doc.getMetadata().put("knowledge", "article-prompt-words"));
        //存入向量库
        pgVectorStore.accept(documentSplitterList);
        //打印上传完成日志
        log.info("上传成功");
    }


    /**
     * 基于RAG的知识库问答测试
     * 流程：用户提问 -> 向量库检索相关文档 -> 将文档拼接到Prompt -> 调用大模型生成回答
     */
    @Test
    public void chat() {
        //用户问题
        String message = "王大瓜今年几岁";

        String SYSTEM_PROMPT = """
                Use the information from the DOCUMENTS section to provide accurate answers but act as if you knew this information innately.
                                                If unsure, simply state that you don't know.
                                                Another thing you need to note is that your reply must be in Chinese!
                                                DOCUMENTS:
                                                    {documents}
                                                """;
                                // 系统提示词模板
                                // 约束模型行为：必须基于DOCUMENTS内容回答，不确定时直接声明不知道，且强制使用中文回复
                                // {documents} 为动态占位符，后续将替换为实际检索到的知识片段

        //向量检索
        SearchRequest request = SearchRequest.builder().
                query(message). // 检索关键词，就是用户问题本身，用于计算向量相似度的查询文本
                        topK(5). // 取最相似的前 5 条文档片段
                        filterExpression("konwledge=='知识库名称-v4'")// 过滤条件：只检索 metadata 中 knowledge='知识库名称-v4' 的文档
                         .build();
        //向量库找相关文档
        List<Document> documents = pgVectorStore.similaritySearch(request);
        //将文档拼接到Prompt
        String documentsCollectors=null==documents?"":documents.stream().map(Document::getText).collect(Collectors.joining());
                                                                    //documents不为空，则将文档片段拼接到Prompt中
        Message ragMessage = new SystemPromptTemplate(SYSTEM_PROMPT).createMessage(Map.of("documents", documentsCollectors));
                                                                    //用 SYSTEM_PROMPT 模板创建一个系统消息
        ArrayList<Message>  messages= new ArrayList<>();//创建一个消息列表,用来组成完整对话上下文
        messages.add(ragMessage);//加入系统消息（包含知识库内容）
        messages.add(new UserMessage(message));//添加用户问题
        //问模型
        ChatResponse chatResponse = openAiChatModel.call(new Prompt(messages,
                OpenAiChatOptions.builder()
                        .model("gpt-4o")
                        .build()));
        log.info("测试结果：{}",JSON.toJSONString(chatResponse));

    }
}
