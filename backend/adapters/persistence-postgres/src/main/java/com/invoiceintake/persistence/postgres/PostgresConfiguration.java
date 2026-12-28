package com.invoiceintake.persistence.postgres;

import com.invoiceintake.domain.port.AuditLog;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.JobQueue;
import com.invoiceintake.domain.port.Transactions;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Supplier;
import org.postgresql.util.PGobject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.jdbc.repository.config.AbstractJdbcConfiguration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@Profile("postgres")
class PostgresConfiguration extends AbstractJdbcConfiguration {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Bean
    InvoiceRepository invoiceRepository(JdbcAggregateOperations jdbc, JdbcClient client) {
        return new PostgresInvoiceRepository(jdbc, client);
    }

    @Bean
    JobQueue jobQueue(JdbcClient jdbc, JdbcAggregateOperations invoices, PlatformTransactionManager manager) {
        return new PostgresJobQueue(jdbc, invoices, new TransactionTemplate(manager));
    }

    @Bean
    AuditLog auditLog(JdbcClient jdbc) {
        return new PostgresAuditLog(jdbc, JSON);
    }

    @Bean
    Transactions transactions(PlatformTransactionManager manager) {
        var template = new TransactionTemplate(manager);
        return new Transactions() {
            @Override
            public <T> T inTransaction(Supplier<T> work) {
                return template.execute(status -> work.get());
            }
        };
    }

    @Override
    protected List<?> userConverters() {
        return List.of(new IssuesToJson(), new JsonToIssues());
    }

    @WritingConverter
    static class IssuesToJson implements Converter<InvoiceRow.Issues, PGobject> {
        @Override
        public PGobject convert(InvoiceRow.Issues issues) {
            var value = new PGobject();
            value.setType("jsonb");
            try {
                value.setValue(JSON.writeValueAsString(issues));
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
            return value;
        }
    }

    @ReadingConverter
    static class JsonToIssues implements Converter<PGobject, InvoiceRow.Issues> {
        @Override
        public InvoiceRow.Issues convert(PGobject value) {
            return JSON.readValue(value.getValue(), InvoiceRow.Issues.class);
        }
    }
}
