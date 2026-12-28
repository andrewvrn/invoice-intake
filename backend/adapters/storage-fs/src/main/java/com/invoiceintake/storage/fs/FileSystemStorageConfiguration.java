package com.invoiceintake.storage.fs;

import com.invoiceintake.domain.port.DocumentStorage;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "app.storage.type", havingValue = "fs")
class FileSystemStorageConfiguration {
    @Bean
    DocumentStorage documentStorage(@Value("${app.storage.fs.root}") Path root) throws IOException {
        return new FileSystemStorage(root);
    }

    /** The bean name gives the health component its name. Needs the storage bean, which creates the root. */
    @Bean
    StorageHealthIndicator storageHealthIndicator(
            DocumentStorage storage, @Value("${app.storage.fs.root}") Path root) {
        return new StorageHealthIndicator(root);
    }
}
