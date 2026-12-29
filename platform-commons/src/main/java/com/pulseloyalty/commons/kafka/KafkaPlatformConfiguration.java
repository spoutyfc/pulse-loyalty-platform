package com.pulseloyalty.commons.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulseloyalty.commons.events.Topics;
import java.util.stream.Stream;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.kafka.support.converter.StringJsonMessageConverter;

/**
 * Kafka conventions for every service: JSON on the wire, bounded exponential retry, then a {@code
 * .dlt} topic. Payload conversion failures are never retried.
 *
 * <p>All services declare the same topics, so start-up order does not decide partition counts.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaPlatformConfiguration {

  @Bean
  KafkaAdmin.NewTopics loyaltyTopics(
      @Value("${pulse.kafka.partitions:6}") int partitions,
      @Value("${pulse.kafka.replicas:1}") int replicas) {
    return new KafkaAdmin.NewTopics(
        Stream.of(Topics.PURCHASES, Topics.POINTS, Topics.BONUS_AWARDS)
            .flatMap(topic -> Stream.of(topic, topic + Topics.DEAD_LETTER_SUFFIX))
            .map(name -> TopicBuilder.name(name).partitions(partitions).replicas(replicas).build())
            .toArray(NewTopic[]::new));
  }

  @Bean
  RecordMessageConverter jsonRecordConverter(ObjectMapper objectMapper) {
    return new StringJsonMessageConverter(objectMapper);
  }

  @Bean
  DefaultErrorHandler kafkaErrorHandler(KafkaOperations<Object, Object> operations) {
    var recoverer =
        new DeadLetterPublishingRecoverer(
            operations,
            (event, failure) ->
                new TopicPartition(event.topic() + Topics.DEAD_LETTER_SUFFIX, event.partition()));
    var backOff = new ExponentialBackOffWithMaxRetries(4);
    backOff.setInitialInterval(250);
    backOff.setMultiplier(3);
    backOff.setMaxInterval(10_000);
    return new DefaultErrorHandler(recoverer, backOff);
  }
}
