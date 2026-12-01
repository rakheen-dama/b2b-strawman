package io.b2mash.b2b.b2bstrawman.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/** Recognises which database constraint a failed write violated, to translate it to a 409. */
public final class ConstraintViolations {

  private ConstraintViolations() {}

  /** Whether {@code e} was raised by the database constraint named {@code constraint}. */
  public static boolean violates(DataIntegrityViolationException e, String constraint) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof ConstraintViolationException violation
          && constraint.equalsIgnoreCase(violation.getConstraintName())) {
        return true;
      }
    }
    return false;
  }
}
