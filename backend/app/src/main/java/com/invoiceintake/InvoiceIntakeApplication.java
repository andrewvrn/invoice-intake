package com.invoiceintake;

import com.invoiceintake.app.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class InvoiceIntakeApplication {
    public static void main(String[] args) {
        SpringApplication.run(InvoiceIntakeApplication.class, args);
    }
}
