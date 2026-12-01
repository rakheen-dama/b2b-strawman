"use client";

import { useId } from "react";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { Badge } from "@b2mash/ui/badge";
import { Label } from "@b2mash/ui/label";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import {
  ALL_BANKING_ACCOUNTS,
  trustAccountLabel,
  trustAccountTypeLabel,
} from "@/lib/trust/account-label";
import { announceAccountSwitch } from "@/lib/trust/account-switch-event";
import type { ResolvedTrustAccount } from "@/lib/trust/resolve-trust-account";
import {
  accountSwitchHref,
  closedToggleHref,
  DEFAULT_PARAMS_TO_DROP,
} from "@/lib/trust/trust-href";

/** The `account` value of "All banking accounts" (Investments only). */
const ALL = "all";

interface TrustAccountSwitcherProps {
  /** Resolved by the server component; the switcher never resolves on its own. */
  resolved: ResolvedTrustAccount;
  /** Offers "All banking accounts", first in the list (Investments). */
  allOption?: boolean;
  /** The account-scoped params removed on a switch. */
  paramsToDrop?: readonly string[];
  /** Answers false to refuse a switch. Only ever passed by a client parent. */
  confirmSwitch?: () => boolean;
}

/**
 * The trust account in view (Phase 95 679A, ADR-405): one Select, written to `?account=`. Hidden
 * while there is nothing to switch to; "Show closed accounts" is offered whenever the firm has a
 * closed one, so its history stays reachable.
 */
export function TrustAccountSwitcher({
  resolved,
  allOption = false,
  paramsToDrop = DEFAULT_PARAMS_TO_DROP,
  confirmSwitch,
}: TrustAccountSwitcherProps) {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const selectId = useId();
  const toggleId = useId();
  const { eligible, scope, account, readOnly, hasClosed, showClosed } = resolved;

  const showSelect =
    eligible.length > 1 || readOnly || scope === "all" || (scope === "none" && eligible.length > 0);
  if (!showSelect && !hasClosed) return null;

  const current = scope === "all" ? ALL : (account?.id ?? "");

  function switchTo(value: string) {
    if (!value || value === current) return;
    if (confirmSwitch && !confirmSwitch()) return;
    announceAccountSwitch();
    router.replace(accountSwitchHref(pathname, searchParams, value, paramsToDrop), {
      scroll: false,
    });
  }

  return (
    <div className="flex min-w-0 flex-wrap items-center gap-x-4 gap-y-2">
      {showSelect && (
        <div className="flex min-w-0 flex-wrap items-center gap-2">
          <Label htmlFor={selectId} className="shrink-0">
            Trust account
          </Label>
          <Select value={current} onValueChange={switchTo}>
            <SelectTrigger
              id={selectId}
              size="sm"
              className="max-w-full min-w-0"
              data-testid="trust-account-switcher"
            >
              <SelectValue placeholder="Trust account" />
            </SelectTrigger>
            <SelectContent
              position="popper"
              align="start"
              className="max-w-(--radix-select-content-available-width)"
            >
              {allOption && <SelectItem value={ALL}>{ALL_BANKING_ACCOUNTS}</SelectItem>}
              {eligible.map((a) => (
                <SelectItem
                  key={a.id}
                  value={a.id}
                  // An unbroken name must not push its badges out of the list (390 px)
                  className="wrap-anywhere"
                  hint={
                    <span className="ml-auto flex flex-wrap items-center justify-end gap-1 pl-3">
                      <Badge variant="neutral">{trustAccountTypeLabel(a)}</Badge>
                      {a.isPrimary && <Badge variant="success">Primary</Badge>}
                      {a.status === "CLOSED" && <Badge variant="neutral">Closed</Badge>}
                    </span>
                  }
                >
                  {trustAccountLabel(a)}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
        </div>
      )}
      {hasClosed && (
        <div className="flex items-center gap-2">
          <Switch
            id={toggleId}
            checked={showClosed}
            onCheckedChange={(on) =>
              router.replace(closedToggleHref(pathname, searchParams, on), { scroll: false })
            }
            data-testid="trust-account-show-closed"
          />
          <Label htmlFor={toggleId}>Show closed accounts</Label>
        </div>
      )}
    </div>
  );
}
