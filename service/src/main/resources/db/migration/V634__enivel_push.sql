ALTER TABLE document_template ADD COLUMN enivel_push boolean NOT NULL DEFAULT false;
ALTER TABLE document_template ALTER COLUMN enivel_push DROP DEFAULT;
ALTER TABLE document_template ADD CONSTRAINT check$enivel_push_not_for_decisions CHECK (
    NOT enivel_push OR type NOT IN (
        'OTHER_DECISION',
        'MIGRATED_DAYCARE_ASSISTANCE_NEED_DECISION',
        'MIGRATED_PRESCHOOL_ASSISTANCE_NEED_DECISION'
    )
);

CREATE TABLE enivel_child_document_push (
    id uuid PRIMARY KEY DEFAULT ext.uuid_generate_v1mc(),
    created_at timestamp with time zone NOT NULL DEFAULT now(),
    updated_at timestamp with time zone NOT NULL DEFAULT now(),
    child_document_id uuid NOT NULL REFERENCES child_document (id) ON DELETE CASCADE,
    pushed_at timestamp with time zone NOT NULL,
    published_version_number integer NOT NULL
);
CREATE UNIQUE INDEX uniq$enivel_child_document_push_document ON enivel_child_document_push (child_document_id);
CREATE TRIGGER set_timestamp BEFORE UPDATE ON enivel_child_document_push
    FOR EACH ROW EXECUTE PROCEDURE trigger_refresh_updated_at();
