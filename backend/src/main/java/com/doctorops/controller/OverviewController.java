package com.doctorops.controller;

import com.doctorops.service.DemoDataService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/overview")
public class OverviewController {

    private final DemoDataService demoData;

    public OverviewController(DemoDataService demoData) {
        this.demoData = demoData;
    }

    /** Seeded demo overview: Postgres, RabbitMQ, Jenkins, AWS RDS/EKS, MongoDB. */
    @GetMapping
    public Map<String, Object> overview() {
        return demoData.overview();
    }
}
