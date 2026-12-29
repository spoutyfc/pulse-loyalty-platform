package com.pulseloyalty.bff.graphql;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import graphql.schema.GraphQLScalarType;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** Maps the DateTime scalar to {@link Instant}, written as an RFC 3339 UTC timestamp. */
final class InstantScalar {

  static final GraphQLScalarType DATE_TIME =
      GraphQLScalarType.newScalar()
          .name("DateTime")
          .description("An RFC 3339 timestamp in UTC")
          .coercing(new InstantCoercing())
          .build();

  private InstantScalar() {}

  private static final class InstantCoercing implements Coercing<Instant, String> {

    @Override
    public String serialize(Object value, GraphQLContext context, Locale locale) {
      if (value instanceof Instant instant) {
        return instant.toString();
      }
      throw new CoercingSerializeException("Expected an Instant");
    }

    @Override
    public Instant parseValue(Object input, GraphQLContext context, Locale locale) {
      try {
        return Instant.parse(input.toString());
      } catch (DateTimeParseException e) {
        throw new CoercingParseValueException("Expected an RFC 3339 timestamp", e);
      }
    }

    @Override
    public Instant parseLiteral(
        Value<?> input, CoercedVariables variables, GraphQLContext context, Locale locale) {
      if (input instanceof StringValue text) {
        try {
          return Instant.parse(text.getValue());
        } catch (DateTimeParseException e) {
          throw new CoercingParseLiteralException("Expected an RFC 3339 timestamp", e);
        }
      }
      throw new CoercingParseLiteralException("Expected a string");
    }
  }
}
