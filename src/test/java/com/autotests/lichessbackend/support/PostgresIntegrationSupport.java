package com.autotests.lichessbackend.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

public abstract class PostgresIntegrationSupport {
    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        var database = PostgresTestDatabase.shared();
        registry.add("spring.datasource.url", database::url);
        registry.add("spring.datasource.username", database::username);
        registry.add("spring.datasource.password", database::password);
    }
}
