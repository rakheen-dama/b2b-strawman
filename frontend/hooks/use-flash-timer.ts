import { useCallback, useEffect, useRef } from "react";

/**
 * A single timer slot for short-lived UI state ("Copied", "Saved", a transient error): returns
 * `flash(callback, ms)`, which runs `callback` after `ms` unless the component unmounts first.
 * Calling it again before the timer fires replaces the pending timer, so a second copy or save
 * gets its full window instead of being cut short by the first one's reset. Called after unmount
 * (an awaited action that resolved late), it does nothing.
 *
 * A bare `setTimeout(() => setX(...), ms)` outlives the component; in tests it can fire after the
 * environment is torn down and fail the run with every test green (F-682A-8).
 */
export function useFlashTimer() {
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const mountedRef = useRef(false);

  useEffect(() => {
    // Set on every run: StrictMode mounts, cleans up and mounts again.
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      if (timerRef.current !== null) clearTimeout(timerRef.current);
      timerRef.current = null;
    };
  }, []);

  return useCallback((callback: () => void, ms: number) => {
    if (!mountedRef.current) return;
    if (timerRef.current !== null) clearTimeout(timerRef.current);
    timerRef.current = setTimeout(() => {
      timerRef.current = null;
      callback();
    }, ms);
  }, []);
}
