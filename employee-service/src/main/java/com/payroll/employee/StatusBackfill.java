package com.payroll.employee;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

@Configuration
@Profile("!sqlite")
public class StatusBackfill {

    private static final Logger log = LoggerFactory.getLogger(StatusBackfill.class);

    @Bean
    ApplicationRunner backfillStatus(MongoTemplate mongo) {
        return args -> {
            long exited = mongo.updateMulti(new Query(Criteria.where("status").exists(false).and("active").is(false)),
                    Update.update("status", "EXITED"), Employee.class).getModifiedCount();
            long active = mongo.updateMulti(new Query(Criteria.where("status").exists(false)),
                    Update.update("status", "ACTIVE"), Employee.class).getModifiedCount();
            if (exited + active > 0) {
                log.info("backfilled employee status: {} ACTIVE, {} EXITED", active, exited);
            }
        };
    }
}
