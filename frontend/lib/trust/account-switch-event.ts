/**
 * Sent on `window` when the user switches the trust account in view, before the new page loads.
 * The screen of the account being left stays mounted until then: anything it still has waiting
 * must be dropped, or it would undo the switch.
 */
const ACCOUNT_SWITCH_EVENT = "kazi:trust-account-switch";

export function announceAccountSwitch(): void {
  window.dispatchEvent(new Event(ACCOUNT_SWITCH_EVENT));
}

/** Returns the function that stops listening. */
export function onAccountSwitch(listener: () => void): () => void {
  window.addEventListener(ACCOUNT_SWITCH_EVENT, listener);
  return () => window.removeEventListener(ACCOUNT_SWITCH_EVENT, listener);
}
