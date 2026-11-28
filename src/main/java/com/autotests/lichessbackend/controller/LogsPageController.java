package com.autotests.lichessbackend.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LogsPageController {
    @GetMapping("/logs-page")
    public String logsPage() {
        return "logs";
    }
}
