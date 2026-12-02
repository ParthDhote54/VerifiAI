package com.verifiai.config;

import com.verifiai.integration.AiClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.client.RestClientException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class DemoModeApi {
    private final AiClient ai;
    private final boolean readOnly;
    private Mode latest;
    private long lastProbe;

    DemoModeApi(AiClient ai, @Value("${verifiai.read-only}") boolean readOnly) {
        this.ai = ai;
        this.readOnly = readOnly;
    }

    @GetMapping("/api/v1/about")
    synchronized Mode about() {
        if (latest != null && System.nanoTime() - lastProbe < 5_000_000_000L) return latest;
        var inactive = new Mode("UNAVAILABLE", "unavailable", readOnly, null, null, false);
        try {
            var observed = ai.runtimeStatus();
            if (observed != null && "ready".equals(observed.status()) && observed.preferences() != null && observed.embeddings() != null) {
                var embeddingMode = observed.embeddings().split(":", 2)[0];
                latest = new Mode(observed.preferences().startsWith("demo-rules-") ? "DETERMINISTIC" : "LIVE_AI",
                        embeddingMode, readOnly, observed.embeddings(), observed.preferences(), true);
            } else latest = inactive;
        } catch (RestClientException unavailable) { latest = inactive; }
        lastProbe = System.nanoTime();
        return latest;
    }

    public record Mode(String preferenceMode, String embeddingMode, boolean readOnly, String embeddingModel, String preferenceModel, boolean aiReady) { }
}
