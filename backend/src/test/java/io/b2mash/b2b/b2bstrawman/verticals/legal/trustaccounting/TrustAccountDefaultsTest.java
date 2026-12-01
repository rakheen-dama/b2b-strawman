package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The default account rule (Phase 95 678A, ADR-405) over its two reads; their SQL — ACTIVE banking
 * only, by opened date and id — is {@code TrustAccountListIntegrationTest}'s.
 */
class TrustAccountDefaultsTest {

  private final TrustAccountRepository repository = mock(TrustAccountRepository.class);
  private final TrustAccountDefaults defaults = new TrustAccountDefaults(repository);

  @Test
  void thePrimaryIsTheDefault() {
    var primary = mock(TrustAccount.class);
    when(repository.findPrimary()).thenReturn(Optional.of(primary));

    assertThat(defaults.defaultBankingAccount()).containsSame(primary);
    verify(repository, never()).findActiveBankingOrdered();
  }

  @Test
  void withoutAPrimary_theFirstOpenBankingAccountIsTheDefault() {
    var first = mock(TrustAccount.class);
    var second = mock(TrustAccount.class);
    when(repository.findPrimary()).thenReturn(Optional.empty());
    when(repository.findActiveBankingOrdered()).thenReturn(List.of(first, second));

    assertThat(defaults.defaultBankingAccount()).containsSame(first);
  }

  @Test
  void withNoOpenBankingAccount_thereIsNoDefault() {
    // An investment-only firm: neither read returns an investment account
    when(repository.findPrimary()).thenReturn(Optional.empty());
    when(repository.findActiveBankingOrdered()).thenReturn(List.of());

    assertThat(defaults.defaultBankingAccount()).isEmpty();
  }
}
