package com.pulseloyalty.bff.graphql;

import com.pulseloyalty.bff.BffProperties;
import graphql.analysis.MaxQueryComplexityInstrumentation;
import graphql.analysis.MaxQueryDepthInstrumentation;
import graphql.scalars.ExtendedScalars;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.execution.RuntimeWiringConfigurer;

@Configuration(proxyBeanMethods = false)
class GraphQlConfiguration {

  @Bean
  RuntimeWiringConfigurer scalars() {
    return wiring ->
        wiring
            .scalar(ExtendedScalars.GraphQLLong)
            .scalar(ExtendedScalars.UUID)
            .scalar(InstantScalar.DATE_TIME);
  }

  /** Depth and complexity limits bound what one request can cost before any resolver runs. */
  @Bean
  MaxQueryDepthInstrumentation maxQueryDepth(BffProperties properties) {
    return new MaxQueryDepthInstrumentation(properties.maxQueryDepth());
  }

  @Bean
  MaxQueryComplexityInstrumentation maxQueryComplexity(BffProperties properties) {
    return new MaxQueryComplexityInstrumentation(properties.maxQueryComplexity());
  }
}
