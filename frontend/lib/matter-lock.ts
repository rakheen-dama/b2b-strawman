import type { MatterStatus } from "@/lib/types";

/**
 * Founder ruling 2026-11-29: closing a matter locks new work and billing until it is reopened (and
 * an archived matter is locked until it is restored). The backend refuses those writes on a CLOSED
 * or ARCHIVED matter, so the matter page hides their create actions. ACTIVE and COMPLETED matters
 * stay open for work.
 */
export function isMatterLockedForWork(status: MatterStatus | null | undefined): boolean {
  return status === "CLOSED" || status === "ARCHIVED";
}
