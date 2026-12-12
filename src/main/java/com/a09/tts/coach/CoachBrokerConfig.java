package com.a09.tts.coach;

import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name="coach.reports.enabled", havingValue="true")
class CoachBrokerConfig {
    @Bean
    Declarables coachQueues(@Value("${coach.reports.queue:fctts.coach.report}") String name) {
        Queue dead = QueueBuilder.durable(name+".dead").build();
        Queue work = QueueBuilder.durable(name).deadLetterExchange("").deadLetterRoutingKey(dead.getName()).build();
        return new Declarables(dead, work);
    }
}
