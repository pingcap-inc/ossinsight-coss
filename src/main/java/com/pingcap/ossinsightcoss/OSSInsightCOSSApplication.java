package com.pingcap.ossinsightcoss;

import com.pingcap.ossinsightcoss.util.FundingReconciliation;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.Map;

@SpringBootApplication
@EnableJpaRepositories
@EnableScheduling
public class OSSInsightCOSSApplication {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("reconcile-funding")) {
            FundingReconciliation.run(args);
            return;
        }
        SpringApplication app = new SpringApplication(OSSInsightCOSSApplication.class);
        app.setDefaultProperties(Map.of("server.address", "127.0.0.1"));
        app.run(args);
    }
}
