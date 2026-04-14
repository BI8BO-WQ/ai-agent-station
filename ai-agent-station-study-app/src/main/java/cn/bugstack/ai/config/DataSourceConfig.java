package cn.bugstack.ai.config;

import com.zaxxer.hikari.HikariDataSource;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.Objects;


@Configuration//标记这是一个Spring配置类，Spring容器会扫描并加载其中的Bean定义
/**
 * 多数据源配置
 */
public class DataSourceConfig {
    @Bean("mysqlDataSource")//将方法返回值注册为Spring Bean，Bean名称为"mysqlDataSource"
    @Primary//标记为主数据源
    public DataSource mysqlDataSource(
            @Value("${spring.datasource.mysql.driver-class-name}") String driverClassName,
            @Value("${spring.datasource.mysql.url}") String url,
            @Value("${spring.datasource.mysql.username}") String username,
            @Value("${spring.datasource.mysql.password}") String password,
            @Value("${spring.datasource.mysql.hikari.maximum-pool-size:10}") int maximumPoolSize,
            @Value("${spring.datasource.mysql.hikari.minimum-idle:5}") int minimumIdle,
            @Value("${spring.datasource.mysql.hikari.idle-timeout:30000}") long idleTimeout,
            @Value("${spring.datasource.mysql.hikari.connection-timeout:30000}") long
                    connectionTimeout,
            @Value("${spring.datasource.mysql.hikari.max-lifetime:1800000}") long maxLifetime) {
        //@Value("${配置项}") ：从配置文件中读取属性值，实现配置外部化
        //:10/5 等表示默认值，当配置文件中没有对应属性时使用
        //这种方式比硬编码更灵活，便于不同环境的配置管理

        // 创建HikariCP连接池,HikariCP是目前性能最优的Java连接池，Spring Boot2.x默认使用
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setDriverClassName(driverClassName);
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);

        // 连接池参数配置
        dataSource.setMaximumPoolSize(maximumPoolSize);     // 最大连接数：10
        dataSource.setMinimumIdle(minimumIdle);             // 最小空闲连接数：5
        dataSource.setIdleTimeout(idleTimeout);             // 空闲超时时间：30秒
        dataSource.setConnectionTimeout(connectionTimeout); // 连接超时时间：30秒
        dataSource.setMaxLifetime(maxLifetime);             // 连接最大生命周期：30分钟
        dataSource.setPoolName("MainHikariPool");           // 连接池名称

        return dataSource;
    }
    @Bean("sqlSessionFactory")
    //Qualifier("mysqlDataSource") ：明确指定注入名为"mysqlDataSource"的Bean
    public SqlSessionFactoryBean sqlSessionFactory(@Qualifier("mysqlDataSource") DataSource mysqlDataSource) throws Exception {
        SqlSessionFactoryBean sqlSessionFactoryBean = new SqlSessionFactoryBean();//MyBatis与Spring集成的核心工厂类
        sqlSessionFactoryBean.setDataSource(mysqlDataSource);

        // 设置MyBatis配置文件位置
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        sqlSessionFactoryBean.setConfigLocation(resolver.getResource("classpath:/mybatis/config/mybatis-config.xml"));
        //指定MyBatis主配置文件，包含全局设置、类型别名等

        // 设置Mapper XML文件位置
        sqlSessionFactoryBean.setMapperLocations(resolver.getResources("classpath:/mybatis/mapper/*.xml"));

        return sqlSessionFactoryBean;
    }

    @Bean("sqlSessionTemplate")
    //MyBatis-Spring提供的线程安全SqlSession实现
    public SqlSessionTemplate sqlSessionTemplate(@Qualifier("sqlSessionFactory") SqlSessionFactoryBean sqlSessionFactory) throws Exception {
        return new SqlSessionTemplate(Objects.requireNonNull(sqlSessionFactory.getObject()));
    }

    @Bean("pgVectorDataSource")
    public DataSource pgVectorDataSource(
            @Value("${spring.datasource.pgvector.driver-class-name}") String driverClassName,
            @Value("${spring.datasource.pgvector.url}") String url,
            @Value("${spring.datasource.pgvector.username}") String username,
            @Value("${spring.datasource.pgvector.password}") String password,
            @Value("${spring.datasource.pgvector.hikari.maximum-pool-size:5}") int maximumPoolSize,
            @Value("${spring.datasource.pgvector.hikari.minimum-idle:2}") int minimumIdle,
            @Value("${spring.datasource.pgvector.hikari.idle-timeout:30000}") long idleTimeout,
            @Value("${spring.datasource.pgvector.hikari.connection-timeout:30000}") long connectionTimeout) {

        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setDriverClassName(driverClassName);
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);

        // 向量库专用连接池配置
        dataSource.setMaximumPoolSize(maximumPoolSize);     // 较小连接数：5
        dataSource.setMinimumIdle(minimumIdle);             // 较少空闲连接：2
        dataSource.setIdleTimeout(idleTimeout);
        dataSource.setConnectionTimeout(connectionTimeout);

        // 向量库特殊配置,快速失败机制：
        dataSource.setInitializationFailTimeout(1);        // 1ms快速失败
        dataSource.setConnectionTestQuery("SELECT 1");      // 连接测试查询
        dataSource.setAutoCommit(true);                     // 自动提交事务
        dataSource.setPoolName("PgVectorHikariPool");       // 连接池名称

        return dataSource;
    }

    @Bean("pgVectorJdbcTemplate")
    //使用JdbcTemplate而不是MyBatis，更适合向量操作的简单SQL
    //向量查询通常是直接的SQL操作，不需要复杂的ORM映射
    public JdbcTemplate pgVectorJdbcTemplate(@Qualifier("pgVectorDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }




}
