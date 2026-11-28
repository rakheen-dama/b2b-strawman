-- D-132 (founder, 2026-11-28): the firm can reopen a court date whose outcome was recorded (HEARD).
-- A reopen returns it to the status it had when the outcome was recorded: SCHEDULED, or POSTPONED for
-- a postponed original (its replacement exists, so it must not come back as a live date). Recorded by
-- CourtCalendarService.recordOutcome from now on; cleared by the reopen. Nullable, no default.
ALTER TABLE court_dates ADD COLUMN IF NOT EXISTS status_before_outcome varchar(20);

-- Outcomes recorded before this column existed: set it only where the audit trail proves it, otherwise
-- leave NULL (the reopen is then refused, never guessed). The audit row is written in the same
-- transaction as the change it records, and the only path that deletes audit rows (retention purge)
-- deletes by an occurred_at cut-off.
--
-- 1. A postpone on the row proves POSTPONED: a POSTPONED court date can only go on to HEARD or
--    CANCELLED, so the postpone preceded the outcome.
UPDATE court_dates cd
   SET status_before_outcome = 'POSTPONED'
 WHERE cd.status = 'HEARD'
   AND cd.status_before_outcome IS NULL
   AND EXISTS (SELECT 1 FROM audit_events ae
                WHERE ae.entity_type = 'court_date'
                  AND ae.entity_id = cd.id
                  AND ae.event_type = 'court_date.postponed');

-- 2. No postpone on the row, and its origin event survives (its own court_date.created, or, for the
--    replacement a postpone created, the parent's court_date.postponed naming it as new_entry_id):
--    every later event of the row survived the cut-off too, so the absence of a postpone proves
--    SCHEDULED.
UPDATE court_dates cd
   SET status_before_outcome = 'SCHEDULED'
 WHERE cd.status = 'HEARD'
   AND cd.status_before_outcome IS NULL
   AND NOT EXISTS (SELECT 1 FROM audit_events ae
                    WHERE ae.entity_type = 'court_date'
                      AND ae.entity_id = cd.id
                      AND ae.event_type = 'court_date.postponed')
   AND (EXISTS (SELECT 1 FROM audit_events ae
                 WHERE ae.entity_type = 'court_date'
                   AND ae.entity_id = cd.id
                   AND ae.event_type = 'court_date.created')
        OR EXISTS (SELECT 1 FROM audit_events ae
                    WHERE ae.entity_type = 'court_date'
                      AND ae.event_type = 'court_date.postponed'
                      AND ae.details ->> 'new_entry_id' = cd.id::text));
