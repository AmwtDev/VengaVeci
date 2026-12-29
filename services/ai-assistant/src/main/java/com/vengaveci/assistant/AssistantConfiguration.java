package com.vengaveci.assistant;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.adapter.out.model.RuleBasedModel;
import com.vengaveci.assistant.application.port.out.GenerationQueue;
import com.vengaveci.assistant.application.port.out.OwnerNotifier;
import com.vengaveci.assistant.application.port.out.RecommendationStore;
import com.vengaveci.assistant.application.usecase.GenerateRecommendationUseCase;
import com.vengaveci.assistant.application.usecase.ModelGateway;
import com.vengaveci.assistant.application.usecase.PromptTemplate;
import com.vengaveci.assistant.application.usecase.ProposalParser;
import com.vengaveci.assistant.application.usecase.RecommendationQueryUseCase;
import com.vengaveci.assistant.application.usecase.RecordDecisionUseCase;
import com.vengaveci.assistant.application.usecase.RequestRecommendationUseCase;
import com.vengaveci.assistant.domain.RescuePricing;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

@Configuration
class AssistantConfiguration {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	@Bean
	RescuePricing rescuePricing(@Value("${assistant.pricing.minimum-margin-rate}") BigDecimal marginRate) {
		return new RescuePricing(marginRate);
	}

	@Bean
	RuleBasedModel ruleBasedModel(ObjectMapper objectMapper) {
		return new RuleBasedModel(objectMapper);
	}

	@Bean(destroyMethod = "shutdownNow")
	ExecutorService modelExecutor() {
		return Executors.newVirtualThreadPerTaskExecutor();
	}

	/**
	 * Only the rule-based model exists until a provider is chosen (AM-88); the gateway still wraps it so that a
	 * provider adapter only has to replace the model given here.
	 */
	@Bean
	ModelGateway modelGateway(RuleBasedModel ruleBasedModel, ExecutorService modelExecutor,
			@Value("${assistant.model.timeout}") Duration timeout,
			@Value("${assistant.model.circuit-breaker.failure-rate-threshold}") float failureRate,
			@Value("${assistant.model.circuit-breaker.minimum-calls}") int minimumCalls,
			@Value("${assistant.model.circuit-breaker.open-for}") Duration openFor) {
		CircuitBreaker breaker = CircuitBreaker.of("recommendation-model", CircuitBreakerConfig.custom()
				.failureRateThreshold(failureRate)
				.minimumNumberOfCalls(minimumCalls)
				.slidingWindowSize(Math.max(minimumCalls, 10))
				.waitDurationInOpenState(openFor)
				.build());
		return new ModelGateway(ruleBasedModel, breaker, modelExecutor, timeout);
	}

	@Bean
	PromptTemplate promptTemplate() {
		return PromptTemplate.load();
	}

	@Bean
	GenerateRecommendationUseCase generateRecommendationUseCase(RecommendationStore store, ModelGateway modelGateway,
			RuleBasedModel ruleBasedModel, ObjectMapper objectMapper, RescuePricing rescuePricing,
			PromptTemplate promptTemplate, OwnerNotifier notifier, Clock clock,
			@Value("${assistant.max-valid-hours}") int maxValidHours) {
		return new GenerateRecommendationUseCase(store, modelGateway, ruleBasedModel, new ProposalParser(objectMapper),
				rescuePricing, promptTemplate, notifier, clock, maxValidHours);
	}

	@Bean
	RequestRecommendationUseCase requestRecommendationUseCase(RecommendationStore store, GenerationQueue queue) {
		return new RequestRecommendationUseCase(store, queue);
	}

	@Bean
	RecommendationQueryUseCase recommendationQueryUseCase(RecommendationStore store, Clock clock) {
		return new RecommendationQueryUseCase(store, clock);
	}

	@Bean
	RecordDecisionUseCase recordDecisionUseCase(RecommendationStore store) {
		return new RecordDecisionUseCase(store);
	}
}
