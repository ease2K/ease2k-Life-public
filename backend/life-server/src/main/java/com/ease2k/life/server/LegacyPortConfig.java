package com.ease2k.life.server;

import org.apache.catalina.connector.Connector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 本地兼容旧版点评入口，两个端口由同一个 Tomcat 提供服务。
 */
@Configuration(proxyBeanMethods = false)
public class LegacyPortConfig {
    /**
     * 默认不额外监听端口，联合启动脚本可按需开启仅限回环地址的兼容入口。
     * @param port 本地兼容端口，零表示关闭
     * @return 同一服务器的连接器配置
     */
    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> reviewPort(
            @Value("${life.legacy-port:0}") int port) {
        return factory -> {
            if (port > 0) {
                var connector = new Connector();
                connector.setPort(port);
                connector.setProperty("address", "127.0.0.1");
                factory.addAdditionalConnectors(connector);
            }
        };
    }
}
