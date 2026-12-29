package com.ease2k.life.server;

import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.github.pagehelper.PageInterceptor;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.support.JdbcTransactionManager;

import javax.sql.DataSource;

/**
 * 两个库分别绑定 Mapper、连接池和本地事务。外卖原有的 JdbcTemplate 和事务沿用主库。
 */
@Configuration(proxyBeanMethods = false)
// 装配层的配送 Mapper 使用外卖库，跨模块的点评实体仍由点评库管理。
@MapperScan(basePackages = {"com.ease2k.life.takeout.mapper", "com.ease2k.life.server.mapper"}, sqlSessionFactoryRef = "takeoutSessions")
@MapperScan(basePackages = "com.ease2k.life.takeout.messaging", sqlSessionFactoryRef = "takeoutSessions",
        annotationClass = org.apache.ibatis.annotations.Mapper.class)
@MapperScan(basePackages = {"com.ease2k.life.review.mapper", "com.ease2k.life.server.review.mapper",
        "com.ease2k.life.user.mapper",
        "com.ease2k.life.merchant.mapper",
        "com.ease2k.life.marketing.mapper"}, sqlSessionFactoryRef = "reviewSessions",
        nameGenerator = FullyQualifiedAnnotationBeanNameGenerator.class)
public class PersistenceConfig {
    /**
     * 消费前从外卖主表核对归属，不能用尚未绑定门店的业务视图判断。
     * @param db 外卖主库
     * @return 仅校验订单归属的查询
     */
    @Bean
    public com.ease2k.life.takeout.messaging.OrderRouting.Ownership lifeOrderOwnership(org.springframework.jdbc.core.JdbcTemplate db) {
        return (shop, order) -> Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM life_orders WHERE id=? AND merchant_id=?)", Boolean.class, order, shop));
    }

    /**
     * 通过点评专用属性配置连接池，保持独立启动的 Bean 名称。
     * @return 点评连接池
     */
    @Bean
    @ConfigurationProperties("life.review")
    public HikariDataSource dataSource() {
        return new HikariDataSource();
    }

    /**
     * 复用外卖原有数据源配置。
     * @param properties 外卖 JDBC 参数
     * @return 外卖连接池
     */
    @Bean
    @Primary
    @ConfigurationProperties("spring.datasource.hikari")
    public HikariDataSource takeoutDataSource(DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder().type(MerchantDataSource.class).build();
    }

    /**
     * 保留外卖订单、库存、事件和缓存失效操作的默认事务边界。
     * @param source 外卖连接池
     * @return 外卖本地事务管理器
     */
    @Bean
    @Primary
    public JdbcTransactionManager transactionManager(@Qualifier("takeoutDataSource") DataSource source) {
        return new JdbcTransactionManager(source);
    }

    /**
     * Life 店铺归属关系写入点评库，不能误落到外卖主库。
     * @param source 点评数据库连接池
     * @return 点评库 JDBC 模板
     */
    @Bean
    public org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate reviewNamedParameterJdbcTemplate(
            @Qualifier("dataSource") DataSource source) {
        return new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(source);
    }

    /**
     * 只为外卖查询安装 PageHelper，避免改变点评 SQL。
     * @param source 外卖连接池
     * @return 外卖会话工厂
     * @throws Exception 映射文件解析失败
     */
    @Bean
    public SqlSessionFactory takeoutSessions(@Qualifier("takeoutDataSource") DataSource source) throws Exception {
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(source);
        var config = new org.apache.ibatis.session.Configuration();
        config.setMapUnderscoreToCamelCase(true);
        config.setDatabaseId("life");
        factory.setConfiguration(config);
        factory.setTypeAliasesPackage("com.ease2k.life.takeout.entity");
        factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/*.xml"));
        factory.setPlugins(new PageInterceptor());
        return factory.getObject();
    }

    /**
     * 点评使用 MyBatis-Plus 的基础映射与独立 XML 目录。
     * @param source 点评连接池
     * @return 点评会话工厂
     * @throws Exception 映射文件解析失败
     */
    @Bean
    public SqlSessionFactory reviewSessions(@Qualifier("dataSource") DataSource source) throws Exception {
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setTypeAliasesPackage("com.ease2k.life.review.entity,com.ease2k.life.user.entity,"
                + "com.ease2k.life.merchant.entity,com.ease2k.life.marketing.entity");
        factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:review-mapper/*.xml"));
        return factory.getObject();
    }
}
