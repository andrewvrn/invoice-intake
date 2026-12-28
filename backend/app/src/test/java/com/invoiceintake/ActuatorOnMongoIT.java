package com.invoiceintake;

import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("mongo")
class ActuatorOnMongoIT extends ActuatorIT {
    @Override
    String database() {
        return "mongo";
    }
}
