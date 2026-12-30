package com.vengaveci.sales.adapter.out.inventory;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.vengaveci.sales.application.port.out.StockAvailability;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.grpc.ManagedChannel;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;

@Configuration
class InventoryGrpcConfiguration {

	/** Plaintext inside the cluster network, as between the other services; the channel connects lazily. */
	@Bean(destroyMethod = "shutdownNow")
	ManagedChannel inventoryChannel(@Value("${sales.inventory.grpc-target}") String target) {
		return NettyChannelBuilder.forTarget(target).usePlaintext().build();
	}

	@Bean
	CircuitBreaker inventoryCircuitBreaker(
			@Value("${sales.inventory.circuit-breaker.failure-rate-threshold:50}") float failureRateThreshold,
			@Value("${sales.inventory.circuit-breaker.minimum-calls:5}") int minimumCalls,
			@Value("${sales.inventory.circuit-breaker.wait-in-open:10s}") Duration waitInOpen) {
		return CircuitBreaker.of("inventory-availability", CircuitBreakerConfig.custom()
				.slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
				.slidingWindowSize(10)
				.minimumNumberOfCalls(minimumCalls)
				.failureRateThreshold(failureRateThreshold)
				.waitDurationInOpenState(waitInOpen)
				.permittedNumberOfCallsInHalfOpenState(2)
				.recordException(exception -> exception instanceof StatusRuntimeException status
						&& !InventoryGrpcAdapter.CALLER_ERRORS.contains(status.getStatus().getCode()))
				.build());
	}

	@Bean
	StockAvailability stockAvailability(
			ManagedChannel inventoryChannel,
			CircuitBreaker inventoryCircuitBreaker,
			@Value("${sales.inventory.timeout:500ms}") Duration timeout) {
		return new InventoryGrpcAdapter(inventoryChannel, timeout, inventoryCircuitBreaker);
	}
}
