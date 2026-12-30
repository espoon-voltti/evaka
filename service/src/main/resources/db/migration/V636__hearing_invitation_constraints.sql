-- recreate the status constraint to account for the new type

ALTER TABLE child_document DROP CONSTRAINT valid_status;
ALTER TABLE child_document
    ADD CONSTRAINT valid_status CHECK (
        CASE
            WHEN type = 'PEDAGOGICAL_REPORT'
                THEN status IN ('DRAFT', 'COMPLETED')
            WHEN type = 'PEDAGOGICAL_ASSESSMENT'
                THEN status IN ('DRAFT', 'COMPLETED')
            WHEN type = 'HOJKS'
                THEN status IN ('DRAFT', 'PREPARED', 'COMPLETED')
            WHEN type = 'MIGRATED_VASU'
                THEN status IN ('COMPLETED')
            WHEN type = 'MIGRATED_LEOPS'
                THEN status IN ('COMPLETED')
            WHEN type = 'MIGRATED_DAYCARE_ASSISTANCE_NEED_DECISION'
                THEN status IN ('COMPLETED')
            WHEN type = 'MIGRATED_PRESCHOOL_ASSISTANCE_NEED_DECISION'
                THEN status IN ('COMPLETED')
            WHEN type = 'VASU'
                THEN status IN ('DRAFT', 'PREPARED', 'COMPLETED')
            WHEN type = 'LEOPS'
                THEN status IN ('DRAFT', 'PREPARED', 'COMPLETED')
            WHEN type = 'CITIZEN_BASIC'
                THEN status IN ('DRAFT', 'CITIZEN_DRAFT', 'COMPLETED')
            WHEN type = 'OTHER_DECISION'
                THEN status IN ('DRAFT', 'DECISION_PROPOSAL', 'COMPLETED')
            WHEN type = 'HEARING_INVITATION'
                THEN status IN ('DRAFT', 'COMPLETED')
            WHEN type = 'OTHER'
                THEN status IN ('DRAFT', 'COMPLETED')
            END
        );

-- a case process may now hold several documents, so silently detaching the survivors
-- when one of them is removed would lose their case identifier
ALTER TABLE child_document DROP CONSTRAINT child_document_process_id_fkey;
ALTER TABLE child_document
    ADD CONSTRAINT child_document_process_id_fkey FOREIGN KEY (process_id) REFERENCES case_process (id);
