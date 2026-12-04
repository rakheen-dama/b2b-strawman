package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The masking rule every surface uses (Phase 95 678A, §20.3.1.7, HB-10). */
class TrustAccountLabelsTest {

  @Test
  void maskedLast4_aNumberLongerThanFour_isItsLastFourCharacters() {
    assertThat(TrustAccountLabels.maskedLast4("62000004821")).isEqualTo("4821");
    assertThat(TrustAccountLabels.maskedLast4("12345")).isEqualTo("2345");
  }

  @Test
  void maskedLast4_isTakenFromTheTrimmedNumber() {
    assertThat(TrustAccountLabels.maskedLast4("  62000004821  ")).isEqualTo("4821");
    assertThat(TrustAccountLabels.maskedLast4("  1234  ")).isNull();
  }

  @Test
  void maskedLast4_fourOrFewerCharacters_blankOrNull_isNull() {
    assertThat(TrustAccountLabels.maskedLast4("1234")).isNull();
    assertThat(TrustAccountLabels.maskedLast4("1")).isNull();
    assertThat(TrustAccountLabels.maskedLast4("   ")).isNull();
    assertThat(TrustAccountLabels.maskedLast4("")).isNull();
    assertThat(TrustAccountLabels.maskedLast4(null)).isNull();
  }

  @Test
  void label_isTheNameAndTheMaskedNumber_neverTheWholeNumber() {
    var label = TrustAccountLabels.label(account("Main Trust", "62000004821"));
    assertThat(label).isEqualTo("Main Trust · ••••4821").doesNotContain("62000004821");
  }

  @Test
  void label_fallsBackToTheName() {
    assertThat(TrustAccountLabels.label(account("Main Trust", "4821"))).isEqualTo("Main Trust");
  }

  @Test
  void labelOf_isTheSameLabelFromTheLastFour() {
    assertThat(TrustAccountLabels.labelOf("Main Trust", "4821")).isEqualTo("Main Trust · ••••4821");
    assertThat(TrustAccountLabels.labelOf("Main Trust", null)).isEqualTo("Main Trust");
  }

  /** FU-95-7d: the Section 35 auditor export's label — the trimmed number in full. */
  @Test
  void fullLabel_isTheNameAndTheWholeTrimmedNumber() {
    assertThat(TrustAccountLabels.fullLabel(account("Main Trust", "  62000004821 ")))
        .isEqualTo("Main Trust · 62000004821");
    // a number too short to mask is still shown in full
    assertThat(TrustAccountLabels.fullLabel(account("Main Trust", "4821")))
        .isEqualTo("Main Trust · 4821");
  }

  @Test
  void fullLabel_blankOrNullNumber_isTheName() {
    assertThat(TrustAccountLabels.fullLabel(account("Main Trust", "   "))).isEqualTo("Main Trust");
    assertThat(TrustAccountLabels.fullLabel(account("Main Trust", null))).isEqualTo("Main Trust");
  }

  private static TrustAccount account(String name, String number) {
    return new TrustAccount(
        name,
        "First National Bank",
        "250655",
        number,
        TrustAccountType.GENERAL,
        false,
        false,
        null,
        LocalDate.of(2026, 1, 1),
        null);
  }
}
