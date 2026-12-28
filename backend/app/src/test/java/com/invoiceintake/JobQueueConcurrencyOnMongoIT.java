package com.invoiceintake;

import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("mongo")
class JobQueueConcurrencyOnMongoIT extends JobQueueConcurrencyIT {}
