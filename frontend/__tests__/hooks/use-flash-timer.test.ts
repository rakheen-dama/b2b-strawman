import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import { cleanup, renderHook } from "@testing-library/react";
import { useFlashTimer } from "@/hooks/use-flash-timer";

describe("useFlashTimer", () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
  });

  it("runs the callback once the time is up", () => {
    const { result } = renderHook(() => useFlashTimer());
    const reset = vi.fn();

    result.current(reset, 2000);
    vi.advanceTimersByTime(1999);
    expect(reset).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(reset).toHaveBeenCalledTimes(1);
  });

  it("cancels the pending callback on unmount", () => {
    const { result, unmount } = renderHook(() => useFlashTimer());
    const reset = vi.fn();

    result.current(reset, 2000);
    unmount();

    expect(vi.getTimerCount()).toBe(0);
    vi.advanceTimersByTime(5000);
    expect(reset).not.toHaveBeenCalled();
  });

  it("starts no timer when called after unmount (an async action that resolved late)", () => {
    const { result, unmount } = renderHook(() => useFlashTimer());
    const flash = result.current;
    const reset = vi.fn();

    unmount();
    flash(reset, 2000);

    expect(vi.getTimerCount()).toBe(0);
    vi.advanceTimersByTime(5000);
    expect(reset).not.toHaveBeenCalled();
  });

  it("still works after a StrictMode mount, cleanup and re-mount", () => {
    const { result } = renderHook(() => useFlashTimer(), { reactStrictMode: true });
    const reset = vi.fn();

    result.current(reset, 2000);
    expect(vi.getTimerCount()).toBe(1);
    vi.advanceTimersByTime(2000);
    expect(reset).toHaveBeenCalledTimes(1);
  });

  it("replaces a pending callback when called again, so only the latest one runs", () => {
    const { result } = renderHook(() => useFlashTimer());
    const first = vi.fn();
    const second = vi.fn();

    result.current(first, 2000);
    vi.advanceTimersByTime(1500);
    result.current(second, 2000);
    expect(vi.getTimerCount()).toBe(1);

    vi.advanceTimersByTime(2000);
    expect(first).not.toHaveBeenCalled();
    expect(second).toHaveBeenCalledTimes(1);
  });

  it("returns the same function across renders", () => {
    const { result, rerender } = renderHook(() => useFlashTimer());
    const before = result.current;
    rerender();
    expect(result.current).toBe(before);
  });

  it("is a no-op to unmount after the timer has already fired", () => {
    const { result, unmount } = renderHook(() => useFlashTimer());
    const clearSpy = vi.spyOn(globalThis, "clearTimeout");

    result.current(vi.fn(), 100);
    vi.advanceTimersByTime(100);
    unmount();

    expect(clearSpy).not.toHaveBeenCalled();
  });
});
