package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

/**
 * How a trust account is named on every surface (Phase 95 678A, §20.3.1.7): "{name} · ••••{last4}",
 * never the full account number. The frontend's {@code trustAccountLabel} formats {@code
 * accountNumberLast4} the same way. The one exception is the confidential Section 35 auditor
 * export, which names its accounts with {@link #fullLabel} (FU-95-7d).
 */
public final class TrustAccountLabels {

  private static final String MASK = "••••";
  private static final int SHOWN = 4;

  private TrustAccountLabels() {}

  /**
   * The last four characters of the trimmed number when it is longer than four, else null (showing
   * four of four would show the whole number).
   */
  public static String maskedLast4(String accountNumber) {
    if (accountNumber == null) {
      return null;
    }
    String trimmed = accountNumber.trim();
    return trimmed.length() > SHOWN ? trimmed.substring(trimmed.length() - SHOWN) : null;
  }

  /** "{name} · ••••{last4}", or the name alone when the number is too short to mask. */
  public static String label(TrustAccount account) {
    return label(account.getAccountName(), account.getAccountNumber());
  }

  /** As {@link #label(TrustAccount)}, for anything with a name and an account number. */
  public static String label(String name, String accountNumber) {
    return labelOf(name, maskedLast4(accountNumber));
  }

  /**
   * As {@link #label(TrustAccount)}, where only the last four are at hand ({@link #maskedLast4};
   * null: the name alone).
   */
  public static String labelOf(String name, String last4) {
    return last4 == null ? name : name + " · " + MASK + last4;
  }

  /**
   * "{name} · {account number}", the trimmed number in full; the name alone when the number is
   * blank. <b>Only for the confidential Section 35 auditor export</b> ({@code
   * Section35DataPackQuery}, FU-95-7d, founder ruling 2026-12-04: LPC Schedule 8 identifies each
   * trust bank account by its full number). That pack is gated by MANAGE_TRUST, audited and marked
   * confidential (FU-95-7b); every other surface names an account with {@link #label}.
   */
  public static String fullLabel(TrustAccount account) {
    String name = account.getAccountName();
    String number = account.getAccountNumber() == null ? "" : account.getAccountNumber().trim();
    return number.isEmpty() ? name : name + " · " + number;
  }
}
