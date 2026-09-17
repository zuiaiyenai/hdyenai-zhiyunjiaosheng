package com.a09.tts.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ApiOnlyEntryController {
    @GetMapping({"/", "/index.html", "/login.html"})
    public ResponseEntity<Void> noLegacyFrontend() {
        return ResponseEntity.notFound().build();
    }
}
