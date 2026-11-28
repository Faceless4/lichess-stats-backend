package com.autotests.lichessbackend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class LichessBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(LichessBackendApplication.class, args);
    }

}
