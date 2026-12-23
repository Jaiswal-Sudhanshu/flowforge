package io.flowforge.controlplane.config;

import io.flowforge.domain.policy.BackoffCalculator;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Shared control-plane beans, OpenAPI metadata, and CORS rules for the operational console.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final FlowForgeProperties properties;

    public WebConfig(FlowForgeProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(properties.corsAllowedOrigins().toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(false);
    }

    @Bean
    public BackoffCalculator backoffCalculator() {
        return new BackoffCalculator();
    }

    @Bean
    public OpenAPI flowForgeOpenApi() {
        return new OpenAPI().info(new Info()
                .title("FlowForge Control Plane API")
                .version("0.1.0")
                .description("Distributed workflow execution, priority scheduling, fenced leasing, "
                        + "heartbeat failure detection, and DLQ operations."));
    }
}
