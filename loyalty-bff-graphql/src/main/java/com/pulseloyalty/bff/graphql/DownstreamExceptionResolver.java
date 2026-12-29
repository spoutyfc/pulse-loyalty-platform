package com.pulseloyalty.bff.graphql;

import com.pulseloyalty.bff.client.DownstreamRejectedException;
import com.pulseloyalty.bff.client.DownstreamUnavailableException;
import graphql.ErrorClassification;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.stereotype.Component;

/** Gives clients a stable {@code extensions.code} for every downstream failure. */
@Component
class DownstreamExceptionResolver extends DataFetcherExceptionResolverAdapter {

  private static final Logger log = LoggerFactory.getLogger(DownstreamExceptionResolver.class);

  @Override
  protected GraphQLError resolveToSingleError(Throwable failure, DataFetchingEnvironment env) {
    return switch (failure) {
      case DownstreamRejectedException e -> error(env, classify(e), e.code(), e.getMessage());
      case DownstreamUnavailableException e -> unavailable(env, e);
      case CallNotPermittedException e -> unavailable(env, e);
      default -> null;
    };
  }

  private static GraphQLError unavailable(DataFetchingEnvironment env, Exception e) {
    log.warn(
        "Field {} could not be resolved: {}", env.getExecutionStepInfo().getPath(), e.toString());
    return error(
        env,
        ErrorType.INTERNAL_ERROR,
        "SERVICE_UNAVAILABLE",
        "This data is temporarily unavailable");
  }

  private static ErrorClassification classify(DownstreamRejectedException e) {
    return e.status() == 404 ? ErrorType.NOT_FOUND : ErrorType.BAD_REQUEST;
  }

  private static GraphQLError error(
      DataFetchingEnvironment env, ErrorClassification type, String code, String message) {
    return GraphqlErrorBuilder.newError(env)
        .errorType(type)
        .message("%s", message)
        .extensions(Map.of("code", code))
        .build();
  }
}
