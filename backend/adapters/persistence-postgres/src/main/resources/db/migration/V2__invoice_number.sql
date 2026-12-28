-- Which invoice was the first with a supplier's number. The primary key decides between two workers
-- that check the same number at the same moment.
create table invoice_number (
  supplier_vat text not null,
  number_key   text not null,
  invoice_id   uuid not null references invoice(id),
  primary key (supplier_vat, number_key)
);

insert into invoice_number (supplier_vat, number_key, invoice_id)
select distinct on (supplier_vat, invoice_number_key) supplier_vat, invoice_number_key, id
  from invoice
 where supplier_vat is not null and invoice_number_key is not null and status <> 'FAILED'
 order by supplier_vat, invoice_number_key, created_at, id;
