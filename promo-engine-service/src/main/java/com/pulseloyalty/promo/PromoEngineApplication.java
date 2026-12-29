package com.pulseloyalty.promo;

import com.pulseloyalty.commons.kafka.KafkaPlatformConfiguration;
import com.pulseloyalty.commons.kafka.OutageClassifier;
import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.kafka.core.KafkaProducerException;

@SpringBootApplication
@Import(KafkaPlatformConfiguration.class)
public class PromoEngineApplication {

  public static void main(String[] args) {
    SpringApplication.run(PromoEngineApplication.class, args);
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  OutageClassifier outageClassifier() {
    return failure ->
        failure instanceof DataAccessResourceFailureException
            || failure instanceof KafkaProducerException;
  }
}
