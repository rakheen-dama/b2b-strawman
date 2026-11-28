package io.b2mash.b2b.b2bstrawman.event;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * Published by {@code CourtCalendarService} when a SCHEDULED court date is cancelled, and for the
 * ORIGINAL row of a postpone. Consumed AFTER_COMMIT by {@code DeadlinePortalSyncService}: a cancel
 * keeps the client's portal deadline row, marked {@code CANCELLED} (D-130); a postpone original
 * deletes it (Phase 89 633B, ADR-363, B4). Cancelling an already-POSTPONED original publishes
 * nothing — the postpone removed it from the portal.
 *
 * <p>{@code reason} is the status literal ({@code CANCELLED} or {@code POSTPONED}) — never the
 * user's free text, which the firm stores in the court date's {@code outcome} field (B10). The
 * {@code details} map carries {@code reason} (same literal) and {@code project_id} (ADR-349).
 *
 * <p>{@code dateType}, {@code scheduledDate}, {@code courtName} and {@code courtReference} are the
 * same portal-safe fields {@link CourtDateScheduledEvent} carries, so the cancelled row is built by
 * the same sanitised-copy builder. Deliberately NO judge / magistrate, outcome or description
 * (B10).
 */
public record CourtDateCancelledEvent(
    String eventType,
    String entityType,
    UUID entityId,
    UUID projectId,
    UUID actorMemberId,
    String actorName,
    String tenantId,
    String orgId,
    Instant occurredAt,
    Map<String, Object> details,
    UUID customerId,
    String reason,
    String dateType,
    LocalDate scheduledDate,
    String courtName,
    String courtReference)
    implements DomainEvent {}
