package com.autotests.lichessbackend.coach;

import java.nio.charset.StandardCharsets;

public class FakeCoachCommand {
    public static void main(String[] args) throws Exception {
        String input = new String(System.in.readAllBytes(), StandardCharsets.UTF_8).strip();
        switch (args[0]) {
            case "ECHO" -> System.out.write(input.getBytes(StandardCharsets.UTF_8));
            case "HANG" -> Thread.sleep(30000);
            case "FLOOD" -> System.out.print("x".repeat(200000));
            case "ENV" -> System.out.print(System.getenv("TEST_DATABASE_PASSWORD") == null);
            default -> System.exit(2);
        }
    }
}
