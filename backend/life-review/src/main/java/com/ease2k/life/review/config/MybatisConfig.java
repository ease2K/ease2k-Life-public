package com.ease2k.life.review.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

/**
 * 点评持久层事务边界，独立启动和联合启动均使用名为 dataSource 的点评连接池。
 */
@Configuration(proxyBeanMethods = false)
public class MybatisConfig {
    /**
     * 指定点评事务管理器，防止误用外卖默认事务。
     * @param source 点评连接池
     * @return 点评事务管理器
     */
    @Bean
    public JdbcTransactionManager reviewTransactionManager(@Qualifier("dataSource") DataSource source) {
        return new JdbcTransactionManager(source);
    }

    /**
     * 秒杀消费使用编程式事务，与点评 Mapper 共用连接池。
     * @param manager 点评事务管理器
     * @return 点评事务模板
     */
    @Bean
    public TransactionTemplate reviewTransactionTemplate(
            @Qualifier("reviewTransactionManager") JdbcTransactionManager manager) {
        return new TransactionTemplate(manager);
    }
}
