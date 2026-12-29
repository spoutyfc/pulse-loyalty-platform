package com.pulseloyalty.core.balance;

import com.google.api.gax.longrunning.OperationFuture;
import com.google.cloud.spanner.DatabaseClient;
import com.google.cloud.spanner.DatabaseId;
import com.google.cloud.spanner.ErrorCode;
import com.google.cloud.spanner.InstanceConfigId;
import com.google.cloud.spanner.InstanceId;
import com.google.cloud.spanner.InstanceInfo;
import com.google.cloud.spanner.Spanner;
import com.google.cloud.spanner.SpannerException;
import com.google.cloud.spanner.SpannerExceptionFactory;
import com.google.cloud.spanner.SpannerOptions;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

@Configuration(proxyBeanMethods = false)
class SpannerConfiguration {

  private static final Logger log = LoggerFactory.getLogger(SpannerConfiguration.class);

  @Bean(destroyMethod = "close")
  Spanner spanner(SpannerProperties properties) {
    var options = SpannerOptions.newBuilder().setProjectId(properties.projectId());
    if (properties.usesEmulator()) {
      options.setEmulatorHost(properties.emulatorHost());
    }
    return options.build().getService();
  }

  @Bean
  DatabaseClient balanceDatabase(Spanner spanner, SpannerProperties properties)
      throws IOException, InterruptedException {
    if (properties.usesEmulator()) {
      provisionEmulator(spanner, properties);
    }
    return spanner.getDatabaseClient(
        DatabaseId.of(properties.projectId(), properties.instanceId(), properties.databaseId()));
  }

  /**
   * The emulator starts empty and forgets everything on restart. On Google Cloud, Terraform applies
   * the same schema file instead (infrastructure/gcp).
   */
  private void provisionEmulator(Spanner spanner, SpannerProperties properties)
      throws IOException, InterruptedException {
    var instance =
        InstanceInfo.newBuilder(InstanceId.of(properties.projectId(), properties.instanceId()))
            .setInstanceConfigId(InstanceConfigId.of(properties.projectId(), "emulator-config"))
            .setDisplayName("Loyalty")
            .setNodeCount(1)
            .build();
    awaitUnlessPresent(spanner.getInstanceAdminClient().createInstance(instance));
    String ddl =
        new ClassPathResource("spanner/schema.sql").getContentAsString(StandardCharsets.UTF_8);
    awaitUnlessPresent(
        spanner
            .getDatabaseAdminClient()
            .createDatabase(
                properties.instanceId(), properties.databaseId(), List.of(ddl.strip())));
    log.info("Spanner emulator ready at {}", properties.emulatorHost());
  }

  private void awaitUnlessPresent(OperationFuture<?, ?> operation) throws InterruptedException {
    try {
      operation.get();
    } catch (ExecutionException e) {
      SpannerException failure = SpannerExceptionFactory.asSpannerException(e.getCause());
      if (failure.getErrorCode() != ErrorCode.ALREADY_EXISTS) {
        throw failure;
      }
    }
  }
}
