package com.vengaveci.assistant.application.usecase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vengaveci.assistant.application.exception.InvalidProposalException;
import com.vengaveci.assistant.application.port.out.ModelInput;
import com.vengaveci.assistant.application.port.out.OwnerNotifier;
import com.vengaveci.assistant.application.port.out.RecommendationModel;
import com.vengaveci.assistant.application.port.out.RecommendationStore;
import com.vengaveci.assistant.domain.Guardrails;
import com.vengaveci.assistant.domain.Proposal;
import com.vengaveci.assistant.domain.Recommendation;
import com.vengaveci.assistant.domain.RecommendationStatus;
import com.vengaveci.assistant.domain.RescuePricing;
import com.vengaveci.assistant.domain.RiskSignal;

/**
 * The worker's job for one risk signal (Sprint 6 pipeline): deterministic prices first, then the model's proposal,
 * parsed strictly and checked by guardrails. When the model fails, times out, has its breaker open, or proposes
 * something a guardrail rejects, the rule-based proposal is used and the reason is recorded. One signal gives at
 * most one recommendation, so a redelivered job changes nothing except sending a notification that was missed.
 */
public class GenerateRecommendationUseCase {

	public static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Guayaquil");
	private static final Logger LOG = LoggerFactory.getLogger(GenerateRecommendationUseCase.class);

	private final RecommendationStore store;
	private final ModelGateway primary;
	private final RecommendationModel rules;
	private final ProposalParser parser;
	private final RescuePricing pricing;
	private final PromptTemplate prompt;
	private final OwnerNotifier notifier;
	private final Clock clock;
	private final int maxValidHours;

	public GenerateRecommendationUseCase(RecommendationStore store, ModelGateway primary, RecommendationModel rules,
			ProposalParser parser, RescuePricing pricing, PromptTemplate prompt, OwnerNotifier notifier, Clock clock,
			int maxValidHours) {
		this.store = store;
		this.primary = primary;
		this.rules = rules;
		this.parser = parser;
		this.pricing = pricing;
		this.prompt = prompt;
		this.notifier = notifier;
		this.clock = clock;
		this.maxValidHours = maxValidHours;
	}

	/** Empty when the lot has already expired and there is nothing left to rescue. */
	public Optional<Recommendation> generate(RiskSignal signal) {
		Optional<Recommendation> existing = store.findBySignal(signal.eventId());
		if (existing.isPresent()) {
			return Optional.of(notifyOnce(existing.get()));
		}
		// MongoDB keeps milliseconds; truncating here keeps what is stored and what is returned the same.
		Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
		int validHours = hoursLeft(signal, now);
		if (validHours < 1) {
			LOG.info("Lot {} expires before a rescue could be picked up; no recommendation.", signal.lotId());
			return Optional.empty();
		}
		RescuePricing.Limits limits = pricing.limits(signal.quantityAtRisk(), signal.unitCostCents());
		ModelInput input = new ModelInput(signal.productId(), signal.quantityAtRisk(), signal.unitCostCents(),
				limits.costCents(), limits.minimumPriceCents(), limits.suggestedPriceCents(), signal.daysToExpiry(),
				signal.averageDailySales(), validHours);

		Attempt attempt = fromModel(input, signal, validHours);
		Recommendation recommendation = store.insert(new Recommendation(
				UUID.randomUUID(), signal.tenantId(), signal.eventId(), signal.lotId(), signal.productId(),
				RecommendationStatus.PENDING_REVIEW, attempt.source(), attempt.proposal(), limits.costCents(),
				limits.minimumPriceCents(), attempt.modelId(), attempt.modelVersion(), prompt.version(),
				prompt.hash(), attempt.fallbackReason(), attempt.violations(), now,
				now.plus(Duration.ofHours(attempt.proposal().validHours())), null, null, null, null, null));
		LOG.info("Recommendation {} for lot {} from {}.", recommendation.id(), signal.lotId(), attempt.source());
		return Optional.of(notifyOnce(recommendation));
	}

	private Attempt fromModel(ModelInput input, RiskSignal signal, int validHours) {
		RecommendationModel model = primary.model();
		if (model.id().equals(rules.id())) {
			return fromRules(input, signal, validHours, null, List.of());
		}
		ModelGateway.Answer answer = primary.ask(input);
		if (answer.failure() != null) {
			return fromRules(input, signal, validHours, answer.failure(), List.of());
		}
		Proposal proposal;
		try {
			proposal = parser.parse(answer.text());
		} catch (InvalidProposalException exception) {
			return fromRules(input, signal, validHours, "SCHEMA_INVALID", List.of());
		}
		List<String> violations = Guardrails.check(proposal, signal, pricing, validHours);
		if (!violations.isEmpty()) {
			return fromRules(input, signal, validHours, "GUARDRAIL_REJECTED", violations);
		}
		return new Attempt(Recommendation.Source.MODEL, proposal, model.id(), model.version(), null, List.of());
	}

	private Attempt fromRules(ModelInput input, RiskSignal signal, int validHours, String fallbackReason,
			List<String> modelViolations) {
		Proposal proposal = parser.parse(rules.propose(input));
		List<String> violations = Guardrails.check(proposal, signal, pricing, validHours);
		if (!violations.isEmpty()) {
			throw new IllegalStateException("The rule-based proposal broke a guardrail: " + violations);
		}
		return new Attempt(Recommendation.Source.RULES, proposal, rules.id(), rules.version(), fallbackReason,
				modelViolations);
	}

	private Recommendation notifyOnce(Recommendation recommendation) {
		if (recommendation.notifiedAt() != null) {
			return recommendation;
		}
		notifier.recommendationReady(recommendation);
		Instant at = clock.instant().truncatedTo(ChronoUnit.MILLIS);
		store.markNotified(recommendation.id(), at);
		return withNotifiedAt(recommendation, at);
	}

	private static Recommendation withNotifiedAt(Recommendation r, Instant at) {
		return new Recommendation(r.id(), r.tenantId(), r.signalEventId(), r.lotId(), r.productId(), r.status(),
				r.source(), r.proposal(), r.costCents(), r.minimumPriceCents(), r.modelId(), r.modelVersion(),
				r.promptVersion(), r.promptHash(), r.fallbackReason(), r.modelViolations(), r.createdAt(),
				r.validUntil(), r.decidedAt(), r.decidedBy(), r.acceptedPromotionId(), r.acceptedPriceCents(), at);
	}

	/** Whole hours until the end of the lot's expiry day in the stores' time zone, capped by the store policy. */
	private int hoursLeft(RiskSignal signal, Instant now) {
		Instant end = signal.expiresOn().plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant();
		long hours = Duration.between(now, end).toHours();
		return (int) Math.max(0, Math.min(maxValidHours, hours));
	}

	private record Attempt(Recommendation.Source source, Proposal proposal, String modelId, String modelVersion,
			String fallbackReason, List<String> violations) {
	}
}
