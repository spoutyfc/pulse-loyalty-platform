package com.pulseloyalty.commons.kafka;

/**
 * Tells an unavailable dependency from a bad record.
 *
 * <p>During an outage every record fails, and dead-lettering them would turn a pause into data
 * loss. Consumers therefore wait for the dependency and keep their position in the partition.
 */
@FunctionalInterface
public interface OutageClassifier {

  boolean isOutage(Throwable failure);

  default boolean causedByOutage(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (isOutage(cause)) {
        return true;
      }
    }
    return false;
  }
}
