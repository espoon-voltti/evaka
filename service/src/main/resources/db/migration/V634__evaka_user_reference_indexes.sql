CREATE INDEX CONCURRENTLY fk$case_process_history_entered_by ON case_process_history (entered_by);
CREATE INDEX CONCURRENTLY fk$decision_resolved_by ON decision (resolved_by) WHERE resolved_by IS NOT NULL;
CREATE INDEX CONCURRENTLY fk$fridge_child_created_by_user ON fridge_child (created_by_user) WHERE created_by_user IS NOT NULL;
CREATE INDEX CONCURRENTLY fk$fridge_child_modified_by_user ON fridge_child (modified_by_user) WHERE modified_by_user IS NOT NULL;
CREATE INDEX CONCURRENTLY fk$holiday_questionnaire_answer_modified_by ON holiday_questionnaire_answer (modified_by);
CREATE INDEX CONCURRENTLY fk$payment_sent_by ON payment (sent_by) WHERE sent_by IS NOT NULL;
