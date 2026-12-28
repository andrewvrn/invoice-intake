create extension if not exists pg_trgm;

create table invoice (
  id                 uuid primary key,
  status             text not null check (status in ('RECEIVED','PROCESSING','EXTRACTED','NEEDS_REVIEW','FAILED')),
  format             text,
  file_sha256        char(64) not null unique,
  file_name          text not null,
  media_type         text not null,
  size_bytes         bigint not null,
  storage_key        text not null,
  supplier_name      text,
  supplier_vat       text,             -- normalized: upper case, letters and digits only
  invoice_number     text,             -- as printed on the invoice
  invoice_number_key text,             -- normalized, used for search and duplicates
  issue_date         date,
  due_date           date,
  currency           char(3),
  net_amount         numeric(14,2),
  vat_amount         numeric(14,2),
  total_amount       numeric(14,2),
  confidence         numeric(3,2),
  issues             jsonb not null default '{"items": []}',
  failure_reason     text,
  uploaded_by        text not null,
  created_at         timestamptz not null default now(),
  updated_at         timestamptz not null default now(),
  version            int not null default 0
);
-- Not unique on purpose: a duplicate goes to review instead of failing the insert.
create index ix_invoice_supplier_number on invoice (supplier_vat, invoice_number_key);
create index ix_invoice_number          on invoice (invoice_number_key);
create index ix_invoice_issue_date      on invoice (issue_date);
create index ix_invoice_created_at      on invoice (created_at);
-- upper() because Spring Data compares with UPPER(...) when the case is ignored.
create index ix_invoice_supplier_trgm   on invoice using gin (upper(supplier_name) gin_trgm_ops);

create table extraction_job (
  id           uuid primary key,
  invoice_id   uuid not null references invoice(id),
  state        text not null default 'PENDING' check (state in ('PENDING','RUNNING','DONE','DEAD')),
  attempts     int  not null default 0,
  max_attempts int  not null default 5,
  run_after    timestamptz not null default now(),
  locked_by    text,
  locked_until timestamptz,
  last_error   text,
  created_at   timestamptz not null default now()
);
create index ix_job_ready   on extraction_job (run_after) where state = 'PENDING';
create index ix_job_running on extraction_job (locked_until) where state = 'RUNNING';

create table audit_event (
  id         uuid primary key,
  invoice_id uuid references invoice(id),
  actor      text not null,
  action     text not null,
  at         timestamptz not null default now(),
  details    jsonb
);
create index ix_audit_invoice on audit_event (invoice_id, at);
