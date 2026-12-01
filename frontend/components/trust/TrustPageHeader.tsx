import { PageHeader, type PageHeaderProps } from "@b2mash/ui/page-header";
import { TrustAccountChip } from "@/components/trust/TrustAccountChip";
import { TrustAccountSwitcher } from "@/components/trust/TrustAccountSwitcher";
import type { ResolvedTrustAccount } from "@/lib/trust/resolve-trust-account";

interface TrustPageHeaderProps extends Omit<PageHeaderProps, "children"> {
  resolved: ResolvedTrustAccount;
  /** The switcher offers "All banking accounts" (Investments). */
  allOption?: boolean;
  /** The account-scoped params removed on a switch; the switcher's own when absent. */
  paramsToDrop?: readonly string[];
  /** Answers false to refuse a switch. Only ever passed by a client parent. */
  confirmSwitch?: () => boolean;
}

/**
 * A trust screen's header: the account in view, named, and the switcher under the title (679A).
 * No toolbar row at all when there is neither (no banking account, open or closed). Server-safe.
 */
export function TrustPageHeader({
  resolved,
  allOption,
  paramsToDrop,
  confirmSwitch,
  ...header
}: TrustPageHeaderProps) {
  const inView = resolved.scope !== "none";
  return (
    <PageHeader {...header}>
      {inView || resolved.hasClosed ? (
        <>
          {inView && <TrustAccountChip account={resolved.account} readOnly={resolved.readOnly} />}
          <TrustAccountSwitcher
            resolved={resolved}
            allOption={allOption}
            paramsToDrop={paramsToDrop}
            confirmSwitch={confirmSwitch}
          />
        </>
      ) : undefined}
    </PageHeader>
  );
}
