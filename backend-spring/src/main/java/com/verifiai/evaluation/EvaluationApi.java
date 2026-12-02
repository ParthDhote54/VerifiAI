package com.verifiai.evaluation;

import com.verifiai.common.ApiException;
import com.verifiai.integration.AiClient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/evaluations")
public class EvaluationApi {
    private final AiClient ai;
    private final EvaluationPredictor predictor;

    public EvaluationApi(AiClient ai, EvaluationPredictor predictor) {
        this.ai = ai;
        this.predictor = predictor;
    }

    @GetMapping("/runs")
    public EvaluationContracts.Page history(@RequestParam(defaultValue = "10") @Min(1) @Max(20) int limit) {
        return ai.evaluationHistory(limit);
    }

    @GetMapping("/runs/{id}")
    public EvaluationContracts.Report details(@PathVariable UUID id) { return ai.evaluation(id); }

    @PostMapping("/runs")
    @ResponseStatus(HttpStatus.CREATED)
    public EvaluationContracts.Report publish(@Valid @RequestBody EvaluationContracts.Report report) {
        if (report.id() != null || report.failures() != null || report.regressions() != null || report.cases() == null) {
            throw ApiException.invalid("Publish measured cases. Report identifiers and findings are assigned by the service");
        }
        return ai.publishEvaluation(report);
    }

    @PostMapping("/predict")
    public EvaluationPredictor.Prediction predict(@Valid @RequestBody EvaluationPredictor.Input input) {
        return predictor.predict(input);
    }

    @PostMapping("/preferences")
    public EvaluationPredictor.PreferencePrediction preferences(@Valid @RequestBody EvaluationPredictor.PreferenceInput input) {
        return predictor.preferences(input);
    }
}
