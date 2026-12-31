-- Additive Managers Notes mail configuration, immutable PDF and durable per-recipient deliveries.
CREATE TABLE IF NOT EXISTS manager_note_mail_config (
  id bigint PRIMARY KEY CONSTRAINT mn_mail_config_location_fk REFERENCES bar_locations(id),
  revision bigint NOT NULL,
  recipients varchar(1810) NOT NULL,
  updated_by varchar(180) NOT NULL,
  updated_at timestamp(6) with time zone NOT NULL
);
CREATE TABLE IF NOT EXISTS manager_note_mail_documents (
  id bigint PRIMARY KEY CONSTRAINT mn_mail_documents_report_fk REFERENCES managers_notes(id),
  location_id bigint NOT NULL CONSTRAINT mn_mail_documents_location_fk REFERENCES bar_locations(id),
  location_name varchar(120) NOT NULL,
  report_date date NOT NULL,
  report_revision bigint NOT NULL,
  content_hash varchar(64) NOT NULL,
  pdf varchar(2097152) NOT NULL,
  created_at timestamp(6) with time zone NOT NULL
);
CREATE TABLE IF NOT EXISTS manager_note_mail_deliveries (
  id varchar(36) PRIMARY KEY,
  document_id bigint NOT NULL CONSTRAINT mn_mail_deliveries_doc_fk REFERENCES manager_note_mail_documents(id),
  recipient varchar(180) NOT NULL,
  subject varchar(240) NOT NULL,
  status varchar(16) NOT NULL,
  created_at timestamp(6) with time zone NOT NULL,
  send_started_at timestamp(6) with time zone,
  sent_at timestamp(6) with time zone,
  sent_by varchar(180),
  send_error_code varchar(40),
  provider_message_id varchar(36),
  delivery_status varchar(16),
  delivery_attempted_at timestamp(6) with time zone,
  delivery_checked_at timestamp(6) with time zone,
  delivery_error_code varchar(40),
  delivery_reconciled_at timestamp(6) with time zone,
  delivery_reconciled_by varchar(180),
  CONSTRAINT manager_note_mail_recipient_uq UNIQUE(document_id,recipient),
  CONSTRAINT manager_note_mail_receipt_uq UNIQUE(provider_message_id)
);
