package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.service.LogService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class LogsController {
    private final LogService logService;

    public LogsController(LogService logService) {
        this.logService = logService;
    }

    @GetMapping("/api/admin/logs")
    public ResponseEntity<List<String>> logs() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(logService.readLastLines());
    }
}
