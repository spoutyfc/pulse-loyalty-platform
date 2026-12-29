package com.pulseloyalty.promo;

import com.pulseloyalty.commons.kafka.KafkaPlatformConfiguration;
import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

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
}
