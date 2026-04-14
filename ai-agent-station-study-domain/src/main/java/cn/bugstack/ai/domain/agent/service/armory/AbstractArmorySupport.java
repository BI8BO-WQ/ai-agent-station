package cn.bugstack.ai.domain.agent.service.armory;

import cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory;
import cn.bugstack.ai.domain.agent.model.entity.ArmoryCommandEntity;
import cn.bugstack.wrench.design.framework.tree.AbstractMultiThreadStrategyRouter;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.ApplicationContext;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeoutException;

/**
 * 统一入口的公共父类
 * 所有后续要参与“装配/加载/规则路由”的节点，都先继承它，这样就不用每个类里重复注入线程池、仓储、容器上下文。
 */
public abstract class AbstractArmorySupport extends AbstractMultiThreadStrategyRouter<ArmoryCommandEntity, DefaultArmoryStrategyFactory.DynamicContext, String> {

    //当前抽象类自己的日志对象
    private final Logger log = LoggerFactory.getLogger(AbstractArmorySupport.class);

    //Spring 容器上下文
    //后面如果需要按名称/类型动态拿Bean，可以通过它获取
    @Resource
    protected ApplicationContext applicationContext;

    // 线程池
    // 后面做并发加载数据时要用
    @Resource
    protected ThreadPoolExecutor threadPoolExecutor;

    // 仓储接口
    // 真正查数据库、拿配置数据，都通过repository 来做
    @Resource
    protected cn.bugstack.ai.domain.agent.adapter.repository.IAgentRepository repository;

    @Override
    protected void multiThread(ArmoryCommandEntity requestParameter, cn.bugstack.ai.domain.agent.service.armory.factory.DefaultArmoryStrategyFactory.DynamicContext dynamicContext) throws ExecutionException, InterruptedException, TimeoutException {
        // 默认实现：当前抽象类自己不处理多线程逻辑
        // 由具体子类（比如 RootNode）根据业务决定怎么并发执行
    }

    protected String beanName(String id) {
        return null;
        // 这是一个“留给子类覆写”的模板方法
        // 例如：
        // AiClientApiNode 会返回 ai_client_api_1001
        // AiClientToolMcpNode 会返回 ai_client_tool_mcp_5003
        // AiClientModelNode 会返回 ai_client_model_2001
    }

    protected String dataName() {
        return null;
       // 这也是模板方法
        // 由各个节点决定，自己要从 DynamicContext 中取哪个 key 的数据
        // 比如：
        // API 节点取 ai_client_api_data_list
        // Tool 节点取 ai_client_tool_mcp_data_list
        // Model 节点取 ai_client_model_data_list
    }

    /**
     * 动态注册 Bean 到 Spring 容器
     */
    protected synchronized <T> void registerBean(String beanName, Class<T> beanClass, T beanInstance) {
        // synchronized：保证并发情况下，同一时刻只有一个线程能执行注册操作
        // 避免多个线程同时注册同名 Bean 发生冲突

        DefaultListableBeanFactory beanFactory =
                (DefaultListableBeanFactory) applicationContext.getAutowireCapableBeanFactory();
        // 从 Spring 容器中拿到真正管理 Bean 的工厂
        // DefaultListableBeanFactory 是 Spring 最核心的 BeanFactory 实现之一

        // 2. 构造 BeanDefinition
        BeanDefinitionBuilder beanDefinitionBuilder =
                BeanDefinitionBuilder.genericBeanDefinition(beanClass, () -> beanInstance);
        // 告诉 Spring：我要注册一个 beanClass 类型的 Bean
        // 并且实际实例对象由 () -> beanInstance 提供

        // 从 builder 中拿到真正的 Bean 定义对象
        BeanDefinition beanDefinition = beanDefinitionBuilder.getRawBeanDefinition();

        // 3. 设置作用域为单例
        // 表示整个 Spring 容器中，这个 Bean 只有一个实例
        beanDefinition.setScope(BeanDefinition.SCOPE_SINGLETON);

        // 4. 如果同名 Bean 已存在，先移除
        if (beanFactory.containsBeanDefinition(beanName)) {
            beanFactory.removeBeanDefinition(beanName);
        }

        // 5. 注册新 Bean
        beanFactory.registerBeanDefinition(beanName, beanDefinition);

        log.info("成功注册Bean: {}", beanName);
    }

    /**
     * 根据 Bean 名称从 Spring 容器获取 Bean
     */
    @SuppressWarnings("unchecked")
    protected <T> T getBean(String beanName) {
        return (T) applicationContext.getBean(beanName);
    }
}



