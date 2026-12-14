package com.dynastywindow.web;

import com.dynastywindow.cache.RefreshLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Data sources", description = "Freshness of cached upstream data")
public class DataSourceController {

    private final RefreshLog refreshLog;

    public DataSourceController(RefreshLog refreshLog) {
        this.refreshLog = refreshLog;
    }

    @GetMapping("/api/data-sources")
    @Operation(summary = "When each daily dataset (players, values per format) last refreshed, and whether the last attempt failed")
    public List<RefreshLog.Status> dataSources() {
        return refreshLog.all();
    }
}
