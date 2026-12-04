package io.b2mash.b2b.b2bstrawman.mcp.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * FU-95-10b: {@code McpFrontDoor} passes an {@code isError} tool result through only when its code
 * is in {@link McpError#HOUSE_CODES}, so every factory's code must be listed there — otherwise a
 * new factory's results would be silently replaced with {@code internal_error}.
 */
public class McpErrorTest {

  /** Every {@link McpError} a public static factory builds (String parameters get {@code "x"}). */
  public static List<McpError> everyFactoryError() {
    return Arrays.stream(McpError.class.getDeclaredMethods())
        .filter(m -> Modifier.isPublic(m.getModifiers()) && Modifier.isStatic(m.getModifiers()))
        .filter(m -> m.getReturnType() == McpError.class)
        .map(McpErrorTest::invoke)
        .toList();
  }

  @Test
  void everyFactoryCodeIsAHouseCode() {
    List<McpError> errors = everyFactoryError();

    // Sanity: the reflection really found the factories (eight today, internalError included).
    assertThat(errors).hasSizeGreaterThanOrEqualTo(8);
    assertThat(errors).extracting(McpError::error).allMatch(McpError.HOUSE_CODES::contains);
  }

  @Test
  void everyHouseCodeIsProducedByAFactory() {
    assertThat(everyFactoryError()).extracting(McpError::error).containsAll(McpError.HOUSE_CODES);
  }

  @Test
  void internalErrorCarriesTheReferenceAndNothingElse() {
    McpError error = McpError.internalError("0123456789ab");

    assertThat(error.error()).isEqualTo("internal_error");
    assertThat(error.message())
        .isEqualTo(
            "Kazi could not complete this request. The error has been logged (reference"
                + " 0123456789ab). Try again, or contact your firm's administrator if it keeps"
                + " happening.");
  }

  private static McpError invoke(Method factory) {
    Object[] args =
        Arrays.stream(factory.getParameterTypes())
            .map(
                type -> {
                  if (type != String.class) {
                    throw new IllegalStateException(
                        "McpErrorTest cannot call " + factory + " — teach it the parameter type");
                  }
                  return "x";
                })
            .toArray();
    try {
      return (McpError) factory.invoke(null, args);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }
}
