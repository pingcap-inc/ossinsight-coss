package com.pingcap.ossinsightcoss;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.Map;

@SpringBootApplication
@EnableJpaRepositories
@EnableScheduling
public class OSSInsightCOSSApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(OSSInsightCOSSApplication.class);
        app.setDefaultProperties(Map.of("server.address", "127.0.0.1"));
        app.run(args);
    }
}
