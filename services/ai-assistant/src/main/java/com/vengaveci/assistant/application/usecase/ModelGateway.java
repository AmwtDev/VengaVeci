package com.vengaveci.assistant.application.usecase;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.vengaveci.assistant.application.port.out.ModelInput;
import com.vengaveci.assistant.application.port.out.RecommendationModel;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/**
 * Calls the model with a timeout inside a circuit breaker (S6-06, ADR-005). A slow or failing provider never holds
 * a worker: after the timeout the call counts as failed, and once enough calls fail the breaker opens and the
 * rule-based proposal is used without calling the provider at all.
 */
public class ModelGateway {

	private final RecommendationModel model;
	private final CircuitBreaker breaker;
	private final ExecutorService executor;
	private final Duration timeout;

	public ModelGateway(RecommendationModel model, CircuitBreaker breaker, ExecutorService executor,
			Duration timeout) {
		this.model = model;
		this.breaker = breaker;
		this.executor = executor;
		this.timeout = timeout;
	}

	public RecommendationModel model() {
		return model;
	}

	public CircuitBreaker.State state() {
		return breaker.getState();
	}

	/** The model's raw answer, or the reason it could not give one. */
	public Answer ask(ModelInput input) {
		try {
			return new Answer(breaker.executeCallable(() -> call(input)), null);
		} catch (CallNotPermittedException exception) {
			return new Answer(null, "CIRCUIT_OPEN");
		} catch (TimeoutException exception) {
			return new Answer(null, "MODEL_TIMEOUT");
		} catch (Exception exception) {
			return new Answer(null, "MODEL_ERROR");
		}
	}

	private String call(ModelInput input) throws Exception {
		Future<String> answer = executor.submit(() -> model.propose(input));
		try {
			return answer.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
		} catch (TimeoutException exception) {
			answer.cancel(true);
			throw exception;
		} catch (ExecutionException exception) {
			throw exception.getCause() instanceof Exception cause ? cause : exception;
		}
	}

	public record Answer(String text, String failure) {
	}
}
