package com.vengaveci.assistant.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.vengaveci.assistant.application.port.out.ModelInput;
import com.vengaveci.assistant.application.port.out.RecommendationModel;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

class ModelGatewayTests {

	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	@AfterEach
	void stop() {
		executor.shutdownNow();
	}

	private static RecommendationModel model(java.util.function.Supplier<String> answer, AtomicInteger calls) {
		return new RecommendationModel() {
			@Override
			public String id() {
				return "fake";
			}

			@Override
			public String version() {
				return "1";
			}

			@Override
			public String propose(ModelInput input) {
				calls.incrementAndGet();
				return answer.get();
			}
		};
	}

	private ModelGateway gateway(RecommendationModel model) {
		CircuitBreaker breaker = CircuitBreaker.of("test", CircuitBreakerConfig.custom()
				.failureRateThreshold(50).minimumNumberOfCalls(2).slidingWindowSize(2)
				.waitDurationInOpenState(Duration.ofMinutes(1)).build());
		return new ModelGateway(model, breaker, executor, Duration.ofMillis(200));
	}

	@Test
	void passesTheAnswerThrough() {
		ModelGateway.Answer answer = gateway(model(() -> "{}", new AtomicInteger())).ask(null);
		assertEquals("{}", answer.text());
		assertNull(answer.failure());
	}

	@Test
	void aSlowModelTimesOutAndAFailingOneOpensTheBreaker() {
		AtomicInteger calls = new AtomicInteger();
		ModelGateway slow = gateway(model(() -> {
			try {
				Thread.sleep(2_000);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
			}
			return "{}";
		}, calls));
		long started = System.nanoTime();
		assertEquals("MODEL_TIMEOUT", slow.ask(null).failure());
		assertEquals(true, System.nanoTime() - started < Duration.ofSeconds(1).toNanos(), "The worker is not held.");

		ModelGateway failing = gateway(model(() -> {
			throw new IllegalStateException("provider down");
		}, calls));
		assertEquals("MODEL_ERROR", failing.ask(null).failure());
		assertEquals("MODEL_ERROR", failing.ask(null).failure());
		assertEquals(CircuitBreaker.State.OPEN, failing.state());
		int before = calls.get();
		assertEquals("CIRCUIT_OPEN", failing.ask(null).failure());
		assertEquals(before, calls.get(), "An open breaker does not call the provider.");
	}
}
