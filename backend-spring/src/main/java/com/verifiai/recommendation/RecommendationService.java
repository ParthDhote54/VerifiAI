package com.verifiai.recommendation;

import com.verifiai.common.ApiException;
import com.verifiai.integration.AiClient;
import com.verifiai.integration.AiContracts;
import com.verifiai.job.JobData;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static com.verifiai.recommendation.Eligibility.Outcome.*;

@Service
public class RecommendationService {
    private final RunStore store;
    private final Eligibility eligibility;
    private final AiClient ai;
    private final MeterRegistry metrics;

    public RecommendationService(RunStore store, Eligibility eligibility, AiClient ai, MeterRegistry metrics) {
        this.store = store;
        this.eligibility = eligibility;
        this.ai = ai;
        this.metrics = metrics;
    }

    public RecommendationRun.View run(String owner, AiContracts.Mode mode, int limit) {
        long started = System.nanoTime();
        var work = store.start(owner, mode, limit);
        RecommendationRun.Result result;
        try {
            result = evaluate(work, mode, limit);
        } catch (ApiException failure) {
            LoggerFactory.getLogger(getClass()).warn("Recommendation run failed runId={} code={}", work.run().id(), failure.code());
            return record(store.finish(owner, work.run().id(), null, failure.code()), started);
        }
        return record(store.finish(owner, work.run().id(), result, null), started);
    }

    private RecommendationRun.View record(RecommendationRun.View run, long started) {
        metrics.timer("verifiai.recommendations.duration", "status", run.status().name())
                .record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
        if (run.result() != null) {
            metrics.counter("verifiai.validation.decisions", "outcome", "REJECTED").increment(run.result().rejected().size());
            metrics.counter("verifiai.validation.decisions", "outcome", "NEEDS_VERIFICATION").increment(run.result().needsVerification().size());
            metrics.counter("verifiai.validation.decisions", "outcome", "ACCEPTED").increment(run.result().accepted().size());
            metrics.timer("verifiai.retrieval.duration").record(run.result().retrievalMs(), TimeUnit.MILLISECONDS);
        }
        return run;
    }

    private RecommendationRun.Result evaluate(RunStore.Work work, AiContracts.Mode mode, int limit) {
        var snapshot = work.run().snapshot();
        Instant asOf = work.run().createdAt();
        var decisions = new LinkedHashMap<UUID, RecommendationRun.Recommendation>();
        var searchJobs = new ArrayList<AiContracts.SearchJob>();
        var documents = new ArrayList<AiContracts.Document>();
        boolean roleAware = mode == AiContracts.Mode.HYBRID_IMPROVED;
        boolean prefilter = mode == AiContracts.Mode.HYBRID || roleAware;
        for (JobData.View job : work.jobs()) {
            var facts = job.details().facts();
            boolean suppressed = snapshot.suppressedJobs() != null && snapshot.suppressedJobs().contains(job.id());
            var decision = suppressed ? eligibility.suppressed()
                    : eligibility.validate(snapshot.candidateFacts(), snapshot.rules(), facts, asOf);
            decisions.put(job.id(), new RecommendationRun.Recommendation(job, decision, null));
            if (suppressed || (prefilter && decision.outcome() == REJECTED)) continue;
            searchJobs.add(RecommendationSignals.job(eligibility, snapshot.skills(), snapshot.rules(), job, asOf, roleAware));
            documents.add(RecommendationSignals.document(job));
        }
        for (int offset = 0; offset < documents.size(); offset += 50) {
            checkDeadline(work.run());
            ai.index(new AiContracts.IndexRequest(documents.subList(offset, Math.min(offset + 50, documents.size()))));
        }
        checkDeadline(work.run());
        var ranked = searchJobs.isEmpty() ? new AiContracts.SearchResult(mode, "none", 0L, List.of())
                : ai.search(new AiContracts.SearchRequest(mode, RecommendationSignals.query(snapshot.rules(), snapshot.skills()), searchJobs, Math.min(100, searchJobs.size())));
        var accepted = new ArrayList<RecommendationRun.Recommendation>();
        var uncertain = new LinkedHashMap<UUID, RecommendationRun.Recommendation>();
        var rejected = new LinkedHashMap<UUID, RecommendationRun.Recommendation>();
        int preliminaryRank = 0;
        for (var item : ranked.ranked()) {
            UUID id = item.ref().id();
            var original = decisions.get(id);
            var recommendation = new RecommendationRun.Recommendation(original.job(), original.decision(), item, null, ++preliminaryRank);
            switch (original.decision().outcome()) {
                case ACCEPTED -> { if (accepted.size() < limit) accepted.add(recommendation); }
                case NEEDS_VERIFICATION -> uncertain.put(id, recommendation);
                case REJECTED -> rejected.put(id, recommendation);
            }
        }
        decisions.forEach((id, result) -> {
            if (result.decision().outcome() == REJECTED) rejected.putIfAbsent(id, result);
            if (result.decision().outcome() == NEEDS_VERIFICATION) uncertain.putIfAbsent(id, result);
        });
        return new RecommendationRun.Result(ranked.embeddingModel(), ranked.retrievalMs(), List.copyOf(accepted),
                List.copyOf(uncertain.values()), List.copyOf(rejected.values()), ranked.ranked().stream().limit(limit).toList(),
                ranked.rankingProfile(), ranked.rankingParameters());
    }

    private void checkDeadline(RecommendationRun run) {
        if (store.isExpired(run)) throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "RUN_DEADLINE_EXCEEDED", "Recommendation run expired");
    }

}
