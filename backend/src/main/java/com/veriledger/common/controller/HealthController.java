package com.veriledger.common.controller;

import com.veriledger.common.response.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final String applicationName;

    public HealthController(@Value("${spring.application.name:veriledger}") String applicationName) {
        this.applicationName = applicationName;
    }

    @GetMapping
    public ApiResponse<Map<String, String>> health() {
        return ApiResponse.ok("Service is running", Map.of(
                "service", applicationName,
                "status", "UP",
                "milestone", "3"
        ));
    }
}
