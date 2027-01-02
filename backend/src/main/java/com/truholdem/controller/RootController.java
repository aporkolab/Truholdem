package com.truholdem.controller;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.Map;

/**
 * What a visitor of the bare API address sees.
 */
@Hidden
@RestController
public class RootController {

    private final String version;

    public RootController(@Value("${app.version}") String version) {
        this.version = version;
    }

    @GetMapping("/")
    public ResponseEntity<Map<String, String>> welcome() {
        return ResponseEntity.ok(Map.of(
                "name", "TruHoldem API",
                "version", version,
                "documentation", ServletUriComponentsBuilder.fromCurrentContextPath()
                        .path("/swagger-ui.html")
                        .toUriString()));
    }
}
