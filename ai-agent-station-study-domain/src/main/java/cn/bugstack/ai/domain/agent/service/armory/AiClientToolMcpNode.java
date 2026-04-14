package cn.bugstack.ai.domain.agent.service.armory;

import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.ai.domain.agent.model.valobj.enums.AiAgentEnumVO;
import cn.bugstack.ai.domain.agent.model.valobj.AiClientToolMcpVO;
import cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory;
import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import com.alibaba.fastjson.JSON;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * MCP客户端配置节点
 *
 * @author xiaofuge bugstack.cn @小傅哥
 * 2025/7/5 12:48
 */
@Slf4j
@Service
public class AiClientToolMcpNode extends AbstractArmorySupport {

    //下一个节点
    @Resource
    private AiClientModeNode  aiClientModelNode;

    @Override
    protected String doApply(ArmoryCommandEntity requestParameter, DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        //打印当前 MCP 节点日志
        log.info("Ai Agent 构建节点，Tool MCP 工具配置{}", JSON.toJSONString(requestParameter));

        // 从上下文取出 MCP 配置数据
        List<AiClientToolMcpVO> aiClientToolMcpList = dynamicContext.getValue(dataName());

        // 如果没有 MCP 配置，不报错，继续往后路由
        if (aiClientToolMcpList == null || aiClientToolMcpList.isEmpty()) {
            log.warn("没有需要被初始化的 ai client tool mcp");
            return router(requestParameter, dynamicContext);
        }

        //遍历MCP配置
        for (AiClientToolMcpVO mcpVO : aiClientToolMcpList) {
            //根据 transportType（sse / stdio）创建具体的 MCP 客户端
            McpSyncClient mcpSyncClient = createMcpSyncClient(mcpVO);

            //注册成 Spring Bean
            //例如 ai_client_tool_mcp_5003
            registerBean(beanName(mcpVO.getMcpId()), McpSyncClient.class, mcpSyncClient);
        }

        return router(requestParameter, dynamicContext);
        // MCP 构建完成后继续到模型节点
    }

    @Override
    public StrategyHandler<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> get(ArmoryCommandEntity requestParameter, DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws Exception {
        // 下一个节点：AiClientModelNode
        return aiClientModelNode;
    }

    @Override
    protected String beanName(String beanId) {
        return AiAgentEnumVO.AI_CLIENT_TOOL_MCP.getBeanName(beanId);
        // 例如 mcpId=5003 -> ai_client_tool_mcp_5003
    }

    @Override
    protected String dataName() {
        return AiAgentEnumVO.AI_CLIENT_TOOL_MCP.getDataName();
        // 从上下文取MCP列表时用的 key
    }

    private McpSyncClient createMcpSyncClient(AiClientToolMcpVO aiClientToolMcpVO) {
        String transportType = aiClientToolMcpVO.getTransportType();
        //判断当前 MCP 配置使用哪种通信方式

        switch (transportType) {
            case "sse" -> {
                // ===== 处理 SSE 类型 MCP =====

                // 取出解析好的 SSE 配置对象
                AiClientToolMcpVO.TransportConfigSse transportConfigSse = aiClientToolMcpVO.getTransportConfigSse();
                // http://127.0.0.1:9999/sse?apikey=DElk89iu8Ehhnbu
                String originalBaseUri = transportConfigSse.getBaseUri();
                String baseUri;
                String sseEndpoint;

                int queryParamStartIndex = originalBaseUri.indexOf("sse");
                if (queryParamStartIndex != -1) {
                    baseUri = originalBaseUri.substring(0, queryParamStartIndex - 1);
                    sseEndpoint = originalBaseUri.substring(queryParamStartIndex - 1);
                } else {
                    baseUri = originalBaseUri;
                    sseEndpoint = transportConfigSse.getSseEndpoint();
                }
                // 这里是在兼容两种写法：
                // 1. baseUri 里已经带 /sse?xxx
                // 2. baseUri 只写主机，sseEndpoint 单独配置

                sseEndpoint = StringUtils.isBlank(sseEndpoint) ? "/sse" : sseEndpoint;
                // 如果 sseEndpoint 没配置，就默认用 /sse

                HttpClientSseClientTransport sseClientTransport = HttpClientSseClientTransport
                        .builder(baseUri) // 使用截取后的 baseUri
                        .sseEndpoint(sseEndpoint) // 使用截取或默认的 sseEndpoint
                        .build();
                // 构造 SSE 传输层

                McpSyncClient mcpSyncClient =
                        McpClient.sync(sseClientTransport)
                                .requestTimeout(Duration.ofMinutes(aiClientToolMcpVO.getRequestTimeout()))
                                .build();
                // 基于 SSE 传输层创建同步 MCP 客户端

                var init_sse = mcpSyncClient.initialize();
                // 初始化握手

                log.info("Tool SSE MCP Initialized {}", init_sse);
                return mcpSyncClient;
            }
            case "stdio" -> {
                // ===== 处理 STDIO 类型 MCP =====
                // 取出解析好的 STDIO 配置对象
                AiClientToolMcpVO.TransportConfigStdio transportConfigStdio = aiClientToolMcpVO.getTransportConfigStdio();
                // 拿到 stdio 配置映射表
                Map<String, AiClientToolMcpVO.TransportConfigStdio.Stdio> stdioMap = transportConfigStdio.getStdio();
                // 根据 mcpName 取出当前 MCP 对应的命令配置
                AiClientToolMcpVO.TransportConfigStdio.Stdio stdio = stdioMap.get(aiClientToolMcpVO.getMcpName());

                // https://github.com/modelcontextprotocol/servers/tree/main/src/filesystem
                var stdioParams = ServerParameters.builder(stdio.getCommand())
                        .args(stdio.getArgs())
                        .env(stdio.getEnv())
                        .build();
                // 根据 mcpName 取出当前 MCP 对应的命令配置

                // 构造基于 stdio 的 MCP 客户端
                var mcpClient = McpClient.sync(new StdioClientTransport(stdioParams))
                        .requestTimeout(Duration.ofSeconds(aiClientToolMcpVO.getRequestTimeout())).build();
                // 初始化握手
                var init_stdio = mcpClient.initialize();

                log.info("Tool Stdio MCP Initialized {}", init_stdio);
                return mcpClient;
            }
        }

        // 如果既不是 sse，也不是 stdio，直接抛异常
        throw new RuntimeException("err! transportType " + transportType + " not exist!");
    }

}
