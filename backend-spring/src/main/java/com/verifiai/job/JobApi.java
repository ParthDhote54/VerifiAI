package com.verifiai.job;

import com.verifiai.common.PageResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;

@RestController
@RequestMapping("/api/v1/jobs")
public class JobApi {
    private final Jobs jobs;
    private final JobCatalogue catalogue;

    public JobApi(Jobs jobs, JobCatalogue catalogue) {
        this.jobs = jobs;
        this.catalogue = catalogue;
    }

    @PostMapping("/import")
    public JobCatalogue.ImportResult importJobs(Principal actor, @Valid @RequestBody JobData.ImportBatch batch) {
        return catalogue.importJobs(actor.getName(), batch);
    }

    @GetMapping
    public PageResult<JobData.View> jobs(@RequestParam(required = false) JobFacts.Role role,
                                        @RequestParam(required = false) JobFacts.Employment employmentType,
                                        @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                                        @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResult.from(jobs.search(role, employmentType, PageRequest.of(page, size, Sort.by("createdAt", "id")))
                .map(JobOpportunity::view));
    }
}
