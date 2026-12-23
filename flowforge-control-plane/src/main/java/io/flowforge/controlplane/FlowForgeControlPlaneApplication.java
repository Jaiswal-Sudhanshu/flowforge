package io.flowforge.controlplane;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * FlowForge Control Plane microservice entry point.
 */
@SpringBootApplication(scanBasePackages = "io.flowforge")
@ConfigurationPropertiesScan("io.flowforge")
@EnableScheduling
public class FlowForgeControlPlaneApplication {
    public static void main(String[] args) {
        SpringApplication.run(FlowForgeControlPlaneApplication.class, args);
    }
}
