ALTER TABLE document_template ADD COLUMN attachments_allowed boolean NOT NULL DEFAULT false;

CREATE TABLE child_document_attachment (
    id uuid PRIMARY KEY DEFAULT ext.uuid_generate_v1mc(),
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL REFERENCES evaka_user (id),
    document_id uuid NOT NULL REFERENCES child_document (id),
    attached_document_id uuid NOT NULL REFERENCES child_document (id),
    CONSTRAINT "check$attachment_not_document_itself" CHECK (attached_document_id <> document_id)
);

CREATE UNIQUE INDEX "uniq$child_document_attachment_document_attached_document" ON child_document_attachment (document_id, attached_document_id);
CREATE INDEX "fk$child_document_attachment_attached_document_id" ON child_document_attachment (attached_document_id);
CREATE INDEX "fk$child_document_attachment_created_by" ON child_document_attachment (created_by);

CREATE TABLE child_document_published_version_attachment (
    id uuid PRIMARY KEY DEFAULT ext.uuid_generate_v1mc(),
    published_version_id uuid NOT NULL REFERENCES child_document_published_version (id),
    attached_version_id uuid NOT NULL REFERENCES child_document_published_version (id)
);

CREATE UNIQUE INDEX "uniq$child_document_published_version_attachment_versions" ON child_document_published_version_attachment (published_version_id, attached_version_id);
CREATE INDEX "fk$child_document_published_version_attachment_attached_version_id" ON child_document_published_version_attachment (attached_version_id);
