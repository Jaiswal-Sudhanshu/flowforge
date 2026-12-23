package io.flowforge.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Declares canonical Kafka topics for local/dev clusters and admin verification.
 */
@Configuration
public class KafkaTopicConfig {
    @Bean
    public NewTopic jobsCriticalTopic() {
        return TopicBuilder.name(TopicNames.JOBS_CRITICAL).partitions(6).replicas(1).build();
    }

    @Bean
    public NewTopic jobsHighTopic() {
        return TopicBuilder.name(TopicNames.JOBS_HIGH).partitions(6).replicas(1).build();
    }

    @Bean
    public NewTopic jobsNormalTopic() {
        return TopicBuilder.name(TopicNames.JOBS_NORMAL).partitions(6).replicas(1).build();
    }

    @Bean
    public NewTopic jobsLowTopic() {
        return TopicBuilder.name(TopicNames.JOBS_LOW).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic jobsLifecycleTopic() {
        return TopicBuilder.name(TopicNames.JOBS_LIFECYCLE).partitions(6).replicas(1).build();
    }

    @Bean
    public NewTopic workerEventsTopic() {
        return TopicBuilder.name(TopicNames.WORKER_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic dlqTopic() {
        return TopicBuilder.name(TopicNames.DLQ).partitions(3).replicas(1).build();
    }
}
