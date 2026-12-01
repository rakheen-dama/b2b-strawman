package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one rule for the account a screen opens on when none is asked for (Phase 95 678A, ADR-405).
 * The frontend never re-implements it: it picks the list row with {@code isDefault}.
 */
@Component
public class TrustAccountDefaults {

  private final TrustAccountRepository trustAccountRepository;

  public TrustAccountDefaults(TrustAccountRepository trustAccountRepository) {
    this.trustAccountRepository = trustAccountRepository;
  }

  /**
   * The primary account ({@code chk_trust_account_primary_banking}: always an ACTIVE banking
   * account), else the first ACTIVE banking account by opened date and id, else empty.
   */
  @Transactional(readOnly = true)
  public Optional<TrustAccount> defaultBankingAccount() {
    return trustAccountRepository
        .findPrimary()
        .or(() -> trustAccountRepository.findActiveBankingOrdered().stream().findFirst());
  }
}
