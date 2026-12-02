package com.verifiai.recommendation;

import com.verifiai.audit.AuditLog;
import com.verifiai.candidate.Candidates;
import com.verifiai.common.ApiException;
import com.verifiai.common.PageResult;
import com.verifiai.config.Settings;
import com.verifiai.feedback.FeedbackHistory;
import com.verifiai.integration.AiContracts;
import com.verifiai.job.JobData;
import com.verifiai.job.JobOpportunity;
import com.verifiai.job.Jobs;
import com.verifiai.preference.PreferenceEvent;
import com.verifiai.preference.PreferenceEvents;
import com.verifiai.security.Accounts;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class RunStore {
    static final int MAX_CATALOGUE = 1000;
    record Work(RecommendationRun run, List<JobData.View> jobs) { }
    private final Candidates candidates;
    private final Jobs jobs;
    private final RecommendationRuns runs;
    private final AuditLog audit;
    private final Settings settings;
    private final DecisionExplanation explanations;
    private final FeedbackHistory feedback;
    private final PreferenceEvents preferenceEvents;
    private final Accounts accounts;

    public RunStore(Candidates candidates, Jobs jobs, RecommendationRuns runs, AuditLog audit, Settings settings,
                    DecisionExplanation explanations, FeedbackHistory feedback, PreferenceEvents preferenceEvents, Accounts accounts) {
        this.candidates = candidates;
        this.jobs = jobs;
        this.runs = runs;
        this.audit = audit;
        this.settings = settings;
        this.explanations = explanations;
        this.feedback = feedback;
        this.preferenceEvents = preferenceEvents;
        this.accounts = accounts;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Work start(String owner, AiContracts.Mode mode, int limit) {
        var candidate = candidates.owned(owner);
        if (accounts.find(owner).onboarding() != Accounts.Onboarding.COMPLETE) throw ApiException.conflict("Review and confirm your preferences before running recommendations");
        var catalogue = jobs.findAll(PageRequest.of(0, MAX_CATALOGUE + 1, Sort.by("createdAt", "id")))
                .map(JobOpportunity::view).getContent();
        if (catalogue.size() > MAX_CATALOGUE) throw ApiException.conflict("Catalogue exceeds the local " + MAX_CATALOGUE + "-job recommendation limit");
        var preferenceModel = preferenceEvents.findByCandidateIdAndVersion(candidate.id(), candidate.preferenceVersion())
                .map(PreferenceEvent::providerModel).orElse(null);
        var snapshot = new RecommendationRun.Snapshot(candidate.experienceYears(), List.copyOf(candidate.skills()),
                List.copyOf(candidate.rules()), catalogue.stream().map(RunStore::ref).toList(), candidate.rowVersion(),
                candidate.region(), candidate.workAuthorizations(), feedback.suppressedIds(candidate.id()), limit,
                Eligibility.VERSION, DecisionExplanation.VERSION, preferenceModel, List.copyOf(catalogue));
        var run = runs.saveAndFlush(new RecommendationRun(candidate.id(), candidate.preferenceVersion(), mode, snapshot));
        audit.record(candidate.id(), owner, "RECOMMENDATION_STARTED", run.id());
        return new Work(run, catalogue);
    }

    @Transactional
    public RecommendationRun.View finish(String owner, UUID id, RecommendationRun.Result result, String error) {
        var candidate = candidates.owned(owner);
        var run = runs.findOwnedForWrite(id, candidate.id()).orElseThrow(ApiException::missing);
        if (run.status() == RecommendationRun.Status.RUNNING) {
            boolean expired = isExpired(run);
            run.finish(expired || result == null ? null : withExplanations(result, run.snapshot()),
                    expired ? "RUN_DEADLINE_EXCEEDED" : error);
            audit.record(candidate.id(), owner, "RECOMMENDATION_" + run.status().name(), id);
        }
        return run.view();
    }

    @Transactional
    public RecommendationRun.View read(String owner, UUID id) {
        return ownedCurrent(owner, id).view();
    }

    @Transactional(readOnly = true)
    public PageResult<RecommendationRun.Summary> history(String owner, int page, int size) {
        var candidate = candidates.owned(owner);
        return PageResult.from(runs.history(candidate.id(), PageRequest.of(page, size)).map(entry ->
                new RecommendationRun.Summary(entry.getId(), entry.getPreferenceVersion(), entry.getStatus(), entry.getMode(),
                        entry.getErrorCode(), entry.getCreatedAt(), entry.getFinishedAt(),
                        RecommendationRun.elapsedMs(entry.getCreatedAt(), entry.getFinishedAt()))));
    }

    @Scheduled(fixedDelayString = "${verifiai.run-reconciliation-ms:10000}", initialDelayString = "${verifiai.run-reconciliation-ms:10000}")
    @Transactional
    public void reconcileExpired() {
        for (var run : runs.expiredForUpdate(Instant.now().minus(settings.runDeadline()))) {
            run.finish(null, "RUN_DEADLINE_EXCEEDED");
            audit.record(run.candidateId(), "system", "RECOMMENDATION_FAILED", run.id());
        }
    }

    @Transactional
    public RecommendationRun.Inspection inspect(String owner, UUID runId, UUID jobId) {
        var run = ownedCurrent(owner, runId);
        var view = run.view();
        var result = view.result();
        if (result == null) throw ApiException.missing();
        var acceptedRank = rank(result.accepted(), jobId);
        var recommendation = acceptedRank == null ? java.util.stream.Stream.concat(result.needsVerification().stream(), result.rejected().stream())
                .filter(item -> item.job().id().equals(jobId)).findFirst().orElseThrow(ApiException::missing)
                : result.accepted().get(acceptedRank - 1);
        Integer preliminaryRank = recommendation.preliminaryRank() != null ? recommendation.preliminaryRank()
                : preliminaryRank(result.preliminaryRanked(), jobId);
        return new RecommendationRun.Inspection(run.id(), run.candidateId(), view.preferenceVersion(), view.createdAt(), view.context(),
                recommendation.job(), recommendation.decision(), recommendation.ranking(), preliminaryRank, acceptedRank, recommendation.explanation());
    }

    private RecommendationRun ownedCurrent(String owner, UUID id) {
        var candidate = candidates.owned(owner);
        var run = runs.findOwnedForWrite(id, candidate.id()).orElseThrow(ApiException::missing);
        if (run.status() == RecommendationRun.Status.RUNNING && isExpired(run)) {
            run.finish(null, "RUN_DEADLINE_EXCEEDED");
            audit.record(candidate.id(), owner, "RECOMMENDATION_FAILED", id);
        }
        return run;
    }

    private Integer rank(List<RecommendationRun.Recommendation> recommendations, UUID jobId) {
        for (int index = 0; index < recommendations.size(); index++) {
            if (recommendations.get(index).job().id().equals(jobId)) return index + 1;
        }
        return null;
    }

    private Integer preliminaryRank(List<AiContracts.Ranked> ranked, UUID jobId) {
        for (int index = 0; index < ranked.size(); index++) {
            if (ranked.get(index).ref().id().equals(jobId)) return index + 1;
        }
        return null;
    }

    private RecommendationRun.Result withExplanations(RecommendationRun.Result result, RecommendationRun.Snapshot snapshot) {
        var candidate = snapshot.candidateFacts();
        return new RecommendationRun.Result(result.embeddingModel(), result.retrievalMs(), explain(result.accepted(), candidate),
                explain(result.needsVerification(), candidate), explain(result.rejected(), candidate), result.preliminaryRanked(),
                result.rankingProfile(), result.rankingParameters());
    }

    private List<RecommendationRun.Recommendation> explain(List<RecommendationRun.Recommendation> recommendations,
                                                            Eligibility.CandidateFacts candidate) {
        return recommendations.stream().map(item -> new RecommendationRun.Recommendation(item.job(), item.decision(), item.ranking(),
                explanations.generate(item.job(), candidate, item.decision()), item.preliminaryRank())).toList();
    }

    boolean isExpired(RecommendationRun run) { return !Instant.now().isBefore(run.createdAt().plus(settings.runDeadline())); }
    static AiContracts.JobRef ref(JobData.View job) { return new AiContracts.JobRef(job.id(), job.contentHash()); }
}
