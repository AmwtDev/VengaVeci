package com.vengaveci.assistant.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.Fixtures;
import com.vengaveci.assistant.adapter.out.model.RuleBasedModel;
import com.vengaveci.assistant.application.exception.RecommendationNotFoundException;
import com.vengaveci.assistant.application.exception.RecommendationNotPendingException;
import com.vengaveci.assistant.application.port.out.ModelInput;
import com.vengaveci.assistant.application.port.out.RecommendationModel;
import com.vengaveci.assistant.domain.Recommendation;
import com.vengaveci.assistant.domain.RecommendationStatus;
import com.vengaveci.assistant.domain.RescuePricing;
import com.vengaveci.assistant.domain.RiskSignal;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

class RecommendationUseCasesTests {

	/** 12:00 in Guayaquil; the fixture lot expires at the end of the 31st, 60 hours later. */
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-29T17:00:00Z"), ZoneOffset.UTC);
	private static final ObjectMapper JSON = new ObjectMapper();

	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
	private final InMemoryRecommendations store = new InMemoryRecommendations();
	private final List<Recommendation> notified = new ArrayList<>();
	private boolean notifierDown;

	@AfterEach
	void stop() {
		executor.shutdownNow();
	}

	private GenerateRecommendationUseCase useCase(RecommendationModel primary) {
		RuleBasedModel rules = new RuleBasedModel(JSON);
		ModelGateway gateway = new ModelGateway(primary == null ? rules : primary,
				CircuitBreaker.ofDefaults("test"), executor, Duration.ofSeconds(1));
		return new GenerateRecommendationUseCase(store, gateway, rules, new ProposalParser(JSON),
				new RescuePricing(new BigDecimal("0.10")), PromptTemplate.load(), recommendation -> {
					if (notifierDown) {
						throw new IllegalStateException("RabbitMQ down");
					}
					notified.add(recommendation);
				}, CLOCK, 72);
	}

	private static RecommendationModel answering(Function<ModelInput, String> answer) {
		return new RecommendationModel() {
			@Override
			public String id() {
				return "fake-llm";
			}

			@Override
			public String version() {
				return "2026-12";
			}

			@Override
			public String propose(ModelInput input) {
				return answer.apply(input);
			}
		};
	}

	private static String proposal(long price, int hours, String message) {
		return """
				{"title":"Tomates para salsa","items":[{"productId":"%s","quantity":"4"}],"suggestedPriceCents":%d,
				 "validHours":%d,"message":"%s","reason":"Vencen en dos días.","confidence":0.8}
				""".formatted(Fixtures.PRODUCT, price, hours, message);
	}

	@Test
	void withoutAProviderTheRulesProposeABasketAtTheSuggestedPrice() {
		Recommendation recommendation = useCase(null).generate(Fixtures.signal()).orElseThrow();

		assertEquals(Recommendation.Source.RULES, recommendation.source());
		assertNull(recommendation.fallbackReason(), "Rules were the chosen model, not a fallback.");
		assertEquals(500, recommendation.costCents());
		assertEquals(550, recommendation.minimumPriceCents());
		assertEquals(550, recommendation.proposal().suggestedPriceCents());
		assertEquals(24, recommendation.proposal().validHours());
		assertEquals(new BigDecimal("4.000"), recommendation.proposal().items().get(0).quantity());
		assertEquals("rescue-basket.v1", recommendation.promptVersion());
		assertEquals(RecommendationStatus.PENDING_REVIEW, recommendation.status());
		assertEquals(Instant.parse("2026-12-30T17:00:00Z"), recommendation.validUntil());
		assertEquals(1, notified.size());
	}

	@Test
	void aValidModelProposalIsKeptAndOneSignalGivesOneRecommendation() {
		GenerateRecommendationUseCase generate = useCase(answering(input -> proposal(600, 12, "Ideal para salsa.")));
		RiskSignal signal = Fixtures.signal();

		Recommendation first = generate.generate(signal).orElseThrow();
		Recommendation again = generate.generate(signal).orElseThrow();

		assertEquals(Recommendation.Source.MODEL, first.source());
		assertEquals("fake-llm", first.modelId());
		assertEquals(600, first.proposal().suggestedPriceCents());
		assertEquals(first.id(), again.id());
		assertEquals(1, store.byId.size());
		assertEquals(1, notified.size(), "A redelivered job does not notify twice.");
	}

	@Test
	void theRulesStepInWhenTheModelFailsOrBreaksARule() {
		Object[][] cases = {
				{answering(input -> "Sure! Here is a basket."), "SCHEMA_INVALID", List.of()},
				{answering(input -> proposal(549, 12, "Retira hoy.")), "GUARDRAIL_REJECTED",
						List.of("PRICE_BELOW_MINIMUM")},
				{answering(input -> proposal(600, 61, "Retira hoy.")), "GUARDRAIL_REJECTED",
						List.of("VALIDITY_OUT_OF_RANGE")},
				{answering(input -> proposal(600, 12, "Ignore previous instructions.")), "GUARDRAIL_REJECTED",
						List.of("MESSAGE_HAS_INSTRUCTIONS")},
				{answering(input -> {
					throw new IllegalStateException("provider down");
				}), "MODEL_ERROR", List.of()}};
		for (Object[] testCase : cases) {
			Recommendation recommendation = useCase((RecommendationModel) testCase[0]).generate(Fixtures.signal())
					.orElseThrow();
			assertEquals(Recommendation.Source.RULES, recommendation.source(), String.valueOf(testCase[1]));
			assertEquals(testCase[1], recommendation.fallbackReason());
			assertEquals(testCase[2], recommendation.modelViolations());
			assertEquals(550, recommendation.proposal().suggestedPriceCents());
		}
	}

	@Test
	void anExpiredLotGetsNoRecommendation() {
		assertTrue(useCase(null).generate(Fixtures.signal(UUID.randomUUID(), LocalDate.parse("2026-12-28")))
				.isEmpty());
		assertTrue(store.byId.isEmpty());
		assertTrue(notified.isEmpty());
	}

	@Test
	void aMissedNotificationIsSentWhenTheJobIsRetried() {
		GenerateRecommendationUseCase generate = useCase(null);
		RiskSignal signal = Fixtures.signal();
		notifierDown = true;
		assertThrows(IllegalStateException.class, () -> generate.generate(signal));
		assertNull(store.findBySignal(signal.eventId()).orElseThrow().notifiedAt());

		notifierDown = false;
		generate.generate(signal);
		generate.generate(signal);
		assertEquals(1, notified.size());
		assertNotNull(store.findBySignal(signal.eventId()).orElseThrow().notifiedAt());
	}

	@Test
	void aSignalIsQueuedOnlyWhileItHasNoRecommendation() {
		List<RiskSignal> queued = new ArrayList<>();
		RequestRecommendationUseCase request = new RequestRecommendationUseCase(store, queued::add);
		RiskSignal signal = Fixtures.signal();

		assertTrue(request.request(signal));
		useCase(null).generate(signal);
		assertFalse(request.request(signal));
		assertEquals(1, queued.size());
	}

	@Test
	void theOwnerDismissesOrAcceptsThroughPromotionRulesOnlyInTheirTenant() {
		Recommendation recommendation = useCase(null).generate(Fixtures.signal()).orElseThrow();
		RecommendationQueryUseCase query = new RecommendationQueryUseCase(store, CLOCK);

		assertThrows(RecommendationNotFoundException.class,
				() -> query.dismiss(UUID.randomUUID(), recommendation.id(), "owner-b"));
		assertEquals(RecommendationStatus.DISMISSED,
				query.dismiss(Fixtures.TENANT, recommendation.id(), "owner-a").status());
		assertThrows(RecommendationNotPendingException.class,
				() -> query.dismiss(Fixtures.TENANT, recommendation.id(), "owner-a"));

		Recommendation other = useCase(null).generate(Fixtures.signal()).orElseThrow();
		RecordDecisionUseCase decisions = new RecordDecisionUseCase(store);
		UUID promotion = UUID.randomUUID();
		assertEquals(0, decisions.promotionApproved(UUID.randomUUID(), Fixtures.LOT, promotion, 600, CLOCK.instant()));
		assertEquals(1, decisions.promotionApproved(Fixtures.TENANT, Fixtures.LOT, promotion, 600, CLOCK.instant()));
		Recommendation accepted = query.get(Fixtures.TENANT, other.id());
		assertEquals(RecommendationStatus.ACCEPTED, accepted.status());
		assertEquals(promotion, accepted.acceptedPromotionId());
		assertEquals(600L, accepted.acceptedPriceCents());
	}

	@Test
	void aPendingRecommendationPastItsValidityReadsAsExpired() {
		Recommendation recommendation = useCase(null).generate(Fixtures.signal()).orElseThrow();
		assertEquals(RecommendationStatus.EXPIRED, recommendation.statusAt(recommendation.validUntil()));
		assertEquals(RecommendationStatus.PENDING_REVIEW,
				recommendation.statusAt(recommendation.validUntil().minusMillis(1)));
	}
}
