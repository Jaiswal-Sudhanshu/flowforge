package io.flowforge.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * FlowForge autonomous Worker Node entry point.
 */
@SpringBootApplication(scanBasePackages = "io.flowforge.worker")
@ConfigurationPropertiesScan("io.flowforge.worker")
@EnableScheduling
public class FlowForgeWorkerApplication {
    public static void main(String[] args) {
        SpringApplication.run(FlowForgeWorkerApplication.class, args);
    }
}
