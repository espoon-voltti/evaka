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
    published boolean NOT NULL,
    CONSTRAINT "check$process_definition_number_not_blank" CHECK (trim(process_definition_number) <> ''),
    CONSTRAINT "check$archive_duration_months_positive" CHECK (archive_duration_months > 0)
);

CREATE TRIGGER set_timestamp BEFORE UPDATE ON document_process FOR EACH ROW EXECUTE PROCEDURE trigger_refresh_updated_at();

-- The step fixes the type of its templates, so the type is part of the key that templates reference
CREATE TABLE document_process_step (
    id uuid PRIMARY KEY DEFAULT ext.uuid_generate_v1mc(),
    created_at timestamp with time zone NOT NULL DEFAULT now(),
    updated_at timestamp with time zone NOT NULL DEFAULT now(),
    process_id uuid NOT NULL REFERENCES document_process (id),
    step_number smallint NOT NULL,
    type document_template_type NOT NULL,
    document_short_name text NOT NULL,
    CONSTRAINT "uniq$document_process_step_number" UNIQUE (process_id, step_number),
    CONSTRAINT "uniq$document_process_step_process_type" UNIQUE (id, process_id, type),
    CONSTRAINT "check$step_number_positive" CHECK (step_number > 0),
    CONSTRAINT "check$document_short_name_not_blank" CHECK (trim(document_short_name) <> '')
);

CREATE TRIGGER set_timestamp BEFORE UPDATE ON document_process_step FOR EACH ROW EXECUTE PROCEDURE trigger_refresh_updated_at();

ALTER TABLE document_template
    ADD COLUMN process_id uuid REFERENCES document_process (id),
    ADD COLUMN process_step_id uuid,
    ADD CONSTRAINT "fk$document_template_process_step" FOREIGN KEY (process_step_id, process_id, type)
        REFERENCES document_process_step (id, process_id, type);

CREATE INDEX "fk$document_template_process_id" ON document_template (process_id);
CREATE INDEX "fk$document_template_process_step_id" ON document_template (process_step_id, process_id, type);

-- Every template with a process definition number becomes a published one-step process
CREATE TEMPORARY TABLE migrated_template_process ON COMMIT DROP AS
SELECT id AS template_id, ext.uuid_generate_v1mc() AS process_id, ext.uuid_generate_v1mc() AS step_id
FROM document_template
WHERE process_definition_number IS NOT NULL;

INSERT INTO document_process (id, name, language, process_definition_number, archive_duration_months, placement_types, archive_externally, published)
SELECT m.process_id, dt.name, dt.language, dt.process_definition_number, dt.archive_duration_months, dt.placement_types, dt.archive_externally, TRUE
FROM migrated_template_process m
JOIN document_template dt ON dt.id = m.template_id;

INSERT INTO document_process_step (id, process_id, step_number, type, document_short_name)
SELECT m.step_id, m.process_id, 1, dt.type, 'asiakirja'
FROM migrated_template_process m
JOIN document_template dt ON dt.id = m.template_id;

ALTER TABLE document_template
    ALTER COLUMN language DROP NOT NULL,
    ALTER COLUMN placement_types DROP NOT NULL;

UPDATE document_template dt
SET process_id = m.process_id, process_step_id = m.step_id, language = NULL, placement_types = NULL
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
    ADD CONSTRAINT "check$process_step_nullability" CHECK ((process_id IS NULL) = (process_step_id IS NULL)),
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
