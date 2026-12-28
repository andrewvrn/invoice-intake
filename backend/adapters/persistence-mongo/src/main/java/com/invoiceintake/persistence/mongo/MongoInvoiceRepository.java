package com.invoiceintake.persistence.mongo;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.InvoiceStatus;
import com.invoiceintake.domain.model.Normalize;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.Page;
import com.invoiceintake.domain.port.SearchCriteria;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.annotation.Id;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

class MongoInvoiceRepository implements InvoiceRepository {
    private final MongoOperations mongo;

    MongoInvoiceRepository(MongoOperations mongo) {
        this.mongo = mongo;
    }

    @Override
    public Optional<Invoice> findById(UUID id) {
        return Optional.ofNullable(mongo.findById(id, InvoiceDocument.class)).map(InvoiceDocument::toDomain);
    }

    @Override
    public Optional<Invoice> findBySha256(String sha256) {
        return Optional.ofNullable(mongo.findOne(query(where("fileSha256").is(sha256)), InvoiceDocument.class))
                .map(InvoiceDocument::toDomain);
    }

    /** The first invoice with a number; the number itself is the document's id, so it is unique. */
    @Document("invoice_numbers")
    record FirstInvoice(@Id String id, UUID invoiceId) {}

    @Override
    public boolean registerNumber(String supplierVat, String invoiceNumber, UUID invoiceId) {
        String vat = Normalize.vat(supplierVat);
        String number = Normalize.invoiceNumber(invoiceNumber);
        if (vat == null || number == null) return true;
        String key = vat + " " + number; // neither part contains a space
        try {
            mongo.insert(new FirstInvoice(key, invoiceId));
            return true;
        } catch (DuplicateKeyException e) {
            UUID first = mongo.findById(key, FirstInvoice.class).invoiceId();
            if (first.equals(invoiceId)) return true;
            boolean failed = mongo.exists(
                    query(where("id").is(first).and("status").is(InvoiceStatus.FAILED)), InvoiceDocument.class);
            // Only one of several candidates still finds the failed invoice in its place.
            return failed && mongo.updateFirst(query(where("id").is(key).and("invoiceId").is(first)),
                    Update.update("invoiceId", invoiceId), FirstInvoice.class).getModifiedCount() == 1;
        }
    }

    @Override
    public Page<Invoice> search(SearchCriteria c) {
        var filters = new ArrayList<Criteria>();
        if (hasText(c.supplier())) {
            // A collation ignores case only for whole values; a part of the name needs a (quoted) pattern.
            Criteria byName = where("supplierName").regex(Pattern.quote(c.supplier().strip()), "i");
            String vat = Normalize.vat(c.supplier());
            filters.add(vat == null ? byName : new Criteria().orOperator(byName, where("supplierVat").is(vat)));
        }
        if (hasText(c.number())) {
            String number = Normalize.invoiceNumber(c.number());
            if (number == null) return new Page<>(List.of(), c.page(), c.size(), 0);
            filters.add(where("invoiceNumberKey").is(number));
        }
        if (c.from() != null) filters.add(where("issueDate").gte(c.from().toString()));
        if (c.to() != null) filters.add(where("issueDate").lte(c.to().toString()));
        if (c.status() != null) filters.add(where("status").is(c.status()));

        Query query = filters.isEmpty() ? new Query() : query(new Criteria().andOperator(filters));
        long total = mongo.count(query, InvoiceDocument.class);
        var documents = mongo.find(query.with(PageRequest.of(c.page(), c.size(), sort(c.sort()))), InvoiceDocument.class);
        return new Page<>(documents.stream().map(InvoiceDocument::toDomain).toList(), c.page(), c.size(), total);
    }

    /** The id is a tiebreaker: without it invoices with equal dates could repeat or vanish between pages. */
    private static Sort sort(SearchCriteria.Sort sort) {
        return switch (sort) {
            case CREATED_DESC -> Sort.by(Sort.Direction.DESC, "createdAt", "id");
            case CREATED_ASC -> Sort.by(Sort.Direction.ASC, "createdAt", "id");
            case ISSUE_DATE_DESC -> Sort.by(Sort.Order.asc("undated"), Sort.Order.desc("issueDate"), Sort.Order.desc("id"));
            case ISSUE_DATE_ASC -> Sort.by(Sort.Order.asc("undated"), Sort.Order.asc("issueDate"), Sort.Order.asc("id"));
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
