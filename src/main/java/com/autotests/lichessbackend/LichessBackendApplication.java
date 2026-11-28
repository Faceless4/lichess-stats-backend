package com.autotests.lichessbackend;

import com.autotests.lichessbackend.development.LocalDevelopmentInitializer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class LichessBackendApplication {

    public static void main(String[] args) {
        var application = new SpringApplication(LichessBackendApplication.class);
        application.addInitializers(new LocalDevelopmentInitializer());
        application.run(args);
    }

}
