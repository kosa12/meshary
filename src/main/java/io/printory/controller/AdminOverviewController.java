package io.printory.controller;

import io.printory.model.AdminOverview;
import io.printory.service.AdminStatistics;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class AdminOverviewController {

    private final AdminStatistics statistics;

    @GetMapping("/api/v1/admin/overview")
    AdminOverview overview() {
        return statistics.overview();
    }
}
