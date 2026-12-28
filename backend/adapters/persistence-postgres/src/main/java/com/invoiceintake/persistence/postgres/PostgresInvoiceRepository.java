package com.invoiceintake.persistence.postgres;

import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.Normalize;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.Page;
import com.invoiceintake.domain.port.SearchCriteria;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.relational.core.query.Criteria;
import org.springframework.data.relational.core.query.Query;
import org.springframework.jdbc.core.simple.JdbcClient;

class PostgresInvoiceRepository implements InvoiceRepository {
    private final JdbcAggregateOperations jdbc;
    private final JdbcClient client;

    PostgresInvoiceRepository(JdbcAggregateOperations jdbc, JdbcClient client) {
        this.jdbc = jdbc;
        this.client = client;
    }

    @Override
    public Optional<Invoice> findById(UUID id) {
        return Optional.ofNullable(jdbc.findById(id, InvoiceRow.class)).map(InvoiceRow::toDomain);
    }

    @Override
    public Optional<Invoice> findBySha256(String sha256) {
        return jdbc.findOne(Query.query(Criteria.where("fileSha256").is(sha256)), InvoiceRow.class)
                .map(InvoiceRow::toDomain);
    }

    @Override
    public boolean registerNumber(String supplierVat, String invoiceNumber, UUID invoiceId) {
        String vat = Normalize.vat(supplierVat);
        String number = Normalize.invoiceNumber(invoiceNumber);
        if (vat == null || number == null) return true;
        // A second writer waits for the first one's commit and then sees its row.
        UUID first = client.sql("""
                        insert into invoice_number as n (supplier_vat, number_key, invoice_id)
                        values (:vat, :number, :id)
                        on conflict (supplier_vat, number_key) do update set invoice_id =
                          case when exists (select 1 from invoice i where i.id = n.invoice_id and i.status = 'FAILED')
                               then excluded.invoice_id else n.invoice_id end
                        returning invoice_id
                        """)
                .param("vat", vat).param("number", number).param("id", invoiceId)
                .query(UUID.class).single();
        return first.equals(invoiceId);
    }

    @Override
    public Page<Invoice> search(SearchCriteria c) {
        var filters = new ArrayList<Criteria>();
        if (hasText(c.supplier())) {
            Criteria byName = Criteria.where("supplierName").like("%" + escapeLike(c.supplier().strip()) + "%").ignoreCase(true);
            String vat = Normalize.vat(c.supplier());
            filters.add(vat == null ? byName : byName.or("supplierVat").is(vat));
        }
        if (hasText(c.number())) {
            String number = Normalize.invoiceNumber(c.number());
            if (number == null) return new Page<>(List.of(), c.page(), c.size(), 0);
            filters.add(Criteria.where("invoiceNumberKey").is(number));
        }
        if (c.from() != null) filters.add(Criteria.where("issueDate").greaterThanOrEquals(c.from()));
        if (c.to() != null) filters.add(Criteria.where("issueDate").lessThanOrEquals(c.to()));
        if (c.status() != null) filters.add(Criteria.where("status").is(c.status()));

        // and() puts every filter in brackets. Criteria.from(list) does not, so the "or" above would swallow the rest.
        var query = Query.query(filters.stream().reduce(Criteria.empty(), Criteria::and));
        long total = jdbc.count(query, InvoiceRow.class);
        var rows = jdbc.findAll(query.with(PageRequest.of(c.page(), c.size(), sort(c.sort()))), InvoiceRow.class);
        return new Page<>(rows.stream().map(InvoiceRow::toDomain).toList(), c.page(), c.size(), total);
    }

    /** The id is a tiebreaker: without it rows with equal dates could repeat or vanish between pages. */
    private static Sort sort(SearchCriteria.Sort sort) {
        return switch (sort) {
            case CREATED_DESC -> Sort.by(Sort.Direction.DESC, "createdAt", "id");
            case CREATED_ASC -> Sort.by(Sort.Direction.ASC, "createdAt", "id");
            case ISSUE_DATE_DESC -> Sort.by(Sort.Order.desc("issueDate").nullsLast(), Sort.Order.desc("id"));
            case ISSUE_DATE_ASC -> Sort.by(Sort.Order.asc("issueDate").nullsLast(), Sort.Order.asc("id"));
        };
    }

    /** The user's % and _ are plain characters, not wildcards. */
    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
