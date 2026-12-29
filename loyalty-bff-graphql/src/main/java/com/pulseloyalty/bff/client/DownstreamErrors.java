package com.pulseloyalty.bff.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.function.Supplier;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResourceAccessException;

/** Turns HTTP and I/O failures into the two exceptions that the rest of the BFF knows. */
final class DownstreamErrors {

  private static final ObjectMapper JSON = new ObjectMapper();

  private DownstreamErrors() {}

  static <T> T translate(String service, Supplier<T> call) {
    try {
      return call.get();
    } catch (ResourceAccessException e) {
      throw new DownstreamUnavailableException(service, e);
    }
  }

  static void raise(String service, ClientHttpResponse response) throws IOException {
    int status = response.getStatusCode().value();
    if (response.getStatusCode().is5xxServerError() || status == 429) {
      throw new DownstreamUnavailableException(service, new IOException("HTTP " + status));
    }
    JsonNode problem;
    try {
      problem = JSON.readTree(response.getBody());
    } catch (IOException e) {
      problem = JSON.createObjectNode();
    }
    throw new DownstreamRejectedException(
        status,
        problem.path("code").asText("HTTP_" + status),
        problem.path("detail").asText("The request was rejected"));
  }
}
