package com.verifiai.recommendation;

import com.verifiai.integration.AiContracts;
import com.verifiai.common.PageResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/recommendations/runs")
public class RecommendationApi {
    public record Input(@NotNull AiContracts.Mode mode, @NotNull @Min(1) @Max(100) Integer limit) { }
    private final RecommendationService recommendations;
    private final RunStore store;

    public RecommendationApi(RecommendationService recommendations, RunStore store) {
        this.recommendations = recommendations;
        this.store = store;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RecommendationRun.View create(Principal actor, @Valid @RequestBody Input input) {
        return recommendations.run(actor.getName(), input.mode(), input.limit());
    }

    @GetMapping("/{id}")
    public RecommendationRun.View get(Principal actor, @PathVariable UUID id) { return store.read(actor.getName(), id); }

    @GetMapping
    public PageResult<RecommendationRun.Summary> history(Principal actor,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return store.history(actor.getName(), page, size);
    }

    @GetMapping("/{runId}/decisions/{jobId}")
    public RecommendationRun.Inspection inspect(Principal actor, @PathVariable UUID runId, @PathVariable UUID jobId) {
        return store.inspect(actor.getName(), runId, jobId);
    }
}
