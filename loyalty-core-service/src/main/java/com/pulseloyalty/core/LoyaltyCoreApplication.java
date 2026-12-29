package com.pulseloyalty.core;

import com.google.cloud.spanner.SpannerException;
import com.pulseloyalty.commons.kafka.KafkaPlatformConfiguration;
import com.pulseloyalty.commons.kafka.OutageClassifier;
import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.CannotCreateTransactionException;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
@Import(KafkaPlatformConfiguration.class)
public class LoyaltyCoreApplication {

  public static void main(String[] args) {
    SpringApplication.run(LoyaltyCoreApplication.class, args);
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  OutageClassifier outageClassifier() {
    return failure ->
        failure instanceof SpannerException
            || failure instanceof DataAccessResourceFailureException
            || failure instanceof CannotCreateTransactionException;
  }

  /** One thread per scheduled job, so that a blocked RabbitMQ relay cannot stall the Kafka one. */
  @Bean
  ThreadPoolTaskScheduler taskScheduler() {
    var scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(3);
    scheduler.setThreadNamePrefix("scheduled-");
    return scheduler;
  }
}
