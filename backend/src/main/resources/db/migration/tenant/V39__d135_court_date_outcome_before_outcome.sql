-- D-135(c) (founder, 2026-11-28): reopening a postponed original restores its "Postponed: <reason>"
-- text. A postpone writes that text into the original's outcome; recording an outcome on the original
-- later overwrote it, and the D-132 reopen (V38) then cleared the outcome. This column keeps the
-- outcome the court date had when its outcome was recorded: CourtCalendarService.recordOutcome sets
-- it next to status_before_outcome, the reopen restores outcome from it and clears it, and editing a
-- recorded outcome never touches it. NULL for a SCHEDULED hearing (it had no outcome), and NULL means
-- the reopen clears the outcome, as before. Nullable, no default.
ALTER TABLE court_dates ADD COLUMN IF NOT EXISTS outcome_before_outcome text;

-- Outcomes recorded before this column existed: fill it only where the audit trail proves the text,
-- otherwise leave NULL. A row qualifies when it is HEARD and V38 (or recordOutcome) recorded that it
-- reopens to POSTPONED, and:
--   * it has exactly one court_date.postponed event (a POSTPONED court date cannot be postponed
--     again). That event's details.reason is the request's reason verbatim ("" when none was given),
--     and the postpone wrote outcome = 'Postponed: ' || reason only when the reason was not blank
--     (Java String.isBlank). A blank reason wrote nothing, so there is nothing provable to restore.
--     Between the postpone and the outcome the text cannot change: a POSTPONED court date can only go
--     to HEARD or CANCELLED, and editing a court date never writes its outcome;
--   * it has no court_date.reopened event: a reopen before this column existed cleared the outcome, so
--     the outcome recorded after it replaced nothing (NULL is then the true value).
-- Audit rows are written in the same transaction as the change they record and are never updated
-- (trigger audit_events_no_update).
UPDATE court_dates cd
   SET outcome_before_outcome = 'Postponed: ' || p.reason
  FROM (SELECT ae.entity_id, min(ae.details ->> 'reason') AS reason
          FROM audit_events ae
         WHERE ae.entity_type = 'court_date'
           AND ae.event_type = 'court_date.postponed'
         GROUP BY ae.entity_id
        HAVING count(*) = 1) p
 WHERE p.entity_id = cd.id
   AND cd.status = 'HEARD'
   AND cd.status_before_outcome = 'POSTPONED'
   AND cd.outcome_before_outcome IS NULL
   AND p.reason ~ '\S'
   AND NOT EXISTS (SELECT 1 FROM audit_events ae
                    WHERE ae.entity_type = 'court_date'
                      AND ae.entity_id = cd.id
                      AND ae.event_type = 'court_date.reopened');
