package com.autotests.lichessbackend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest
class LichessBackendApplicationTests extends com.autotests.lichessbackend.support.PostgresIntegrationSupport {

    @Test
    void contextLoads() {
    }

}
