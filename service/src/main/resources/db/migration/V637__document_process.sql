CREATE TABLE document_process (
    id uuid PRIMARY KEY DEFAULT ext.uuid_generate_v1mc(),
    created_at timestamp with time zone NOT NULL DEFAULT now(),
    updated_at timestamp with time zone NOT NULL DEFAULT now(),
    name text NOT NULL,
    language ui_language NOT NULL,
    process_definition_number text NOT NULL,
    archive_duration_months smallint NOT NULL,
    placement_types placement_type[] NOT NULL,
    archive_externally boolean NOT NULL,
    CONSTRAINT "check$process_definition_number_not_blank" CHECK (trim(process_definition_number) <> ''),
    CONSTRAINT "check$archive_duration_months_positive" CHECK (archive_duration_months > 0)
);

CREATE TRIGGER set_timestamp BEFORE UPDATE ON document_process FOR EACH ROW EXECUTE PROCEDURE trigger_refresh_updated_at();

ALTER TABLE document_template ADD COLUMN process_id uuid REFERENCES document_process (id);

CREATE INDEX "fk$document_template_process_id" ON document_template (process_id);

-- Every template with a process definition number becomes a process of its own
CREATE TEMPORARY TABLE migrated_template_process ON COMMIT DROP AS
SELECT id AS template_id, ext.uuid_generate_v1mc() AS process_id
FROM document_template
WHERE process_definition_number IS NOT NULL;

INSERT INTO document_process (id, name, language, process_definition_number, archive_duration_months, placement_types, archive_externally)
SELECT m.process_id, dt.name, dt.language, dt.process_definition_number, dt.archive_duration_months, dt.placement_types, dt.archive_externally
FROM migrated_template_process m
JOIN document_template dt ON dt.id = m.template_id;

ALTER TABLE document_template
    ALTER COLUMN language DROP NOT NULL,
    ALTER COLUMN placement_types DROP NOT NULL;

UPDATE document_template dt
SET process_id = m.process_id, language = NULL, placement_types = NULL
FROM migrated_template_process m
WHERE dt.id = m.template_id;

-- The confidentiality period and basis are case metadata, so plain templates don't need them
ALTER TABLE document_template
    DROP CONSTRAINT "check$archive_duration_months_positive",
    DROP CONSTRAINT "check$archive_externally_requires_metadata",
    DROP CONSTRAINT "check$archive_fields_nullability",
    DROP CONSTRAINT "check$process_definition_number_not_blank",
    DROP CONSTRAINT document_template_confidentiality_check,
    DROP COLUMN process_definition_number,
    DROP COLUMN archive_duration_months,
    DROP COLUMN archive_externally,
    ADD CONSTRAINT "check$plain_template_settings" CHECK (
        (process_id IS NULL) = (language IS NOT NULL) AND (process_id IS NULL) = (placement_types IS NOT NULL)
    ),
    ADD CONSTRAINT "check$confidentiality_metadata" CHECK (
        NOT confidential OR process_id IS NULL OR (confidentiality_duration_years IS NOT NULL AND confidentiality_basis IS NOT NULL)
    );

ALTER TABLE case_process ADD COLUMN document_process_id uuid REFERENCES document_process (id);

CREATE INDEX "fk$case_process_document_process_id" ON case_process (document_process_id);

UPDATE case_process cp
SET document_process_id = dt.process_id
FROM child_document cd
JOIN document_template dt ON dt.id = cd.template_id
WHERE cd.process_id = cp.id;

-- Until now every case held exactly one document, which was its outcome
ALTER TABLE child_document
    ADD COLUMN case_primary boolean,
    ADD CONSTRAINT "check$case_primary_only_in_case" CHECK (NOT case_primary OR process_id IS NOT NULL);

UPDATE child_document SET case_primary = (process_id IS NOT NULL);

ALTER TABLE child_document ALTER COLUMN case_primary SET NOT NULL;

CREATE UNIQUE INDEX "uniq$child_document_case_primary" ON child_document (process_id) WHERE case_primary;
CREATE UNIQUE INDEX "uniq$child_document_case_unfinished" ON child_document (process_id) WHERE status <> 'COMPLETED';

CREATE OR REPLACE FUNCTION trigger_prevent_unarchived_document_deletion() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    -- Check if the document's process requires external archiving,
    -- the document hasn't been archived yet, and the status is not DRAFT
    IF EXISTS (
        SELECT 1
        FROM document_template dt
        JOIN document_process dp ON dp.id = dt.process_id
        WHERE dt.id = OLD.template_id
        AND dp.archive_externally = true
        AND OLD.archived_at IS NULL
        AND OLD.status != 'DRAFT'
    ) THEN
        RAISE EXCEPTION 'Cannot delete child document (id: %) - document must be archived before deletion (template requires external archiving and document status is %)', OLD.id, OLD.status;
    END IF;
    RETURN OLD;
END
$$;
