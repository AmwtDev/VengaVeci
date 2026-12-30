package com.vengaveci.sales.adapter.out.inventory;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;

import com.vengaveci.contracts.inventory.v1.CheckAvailabilityRequest;
import com.vengaveci.contracts.inventory.v1.CheckAvailabilityResponse;
import com.vengaveci.contracts.inventory.v1.ItemRequest;
import com.vengaveci.contracts.inventory.v1.StockAvailabilityGrpc;
import com.vengaveci.sales.application.port.out.StockAvailability;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.grpc.CallCredentials;
import io.grpc.Channel;
import io.grpc.Metadata;
import io.grpc.StatusRuntimeException;

/**
 * Calls Inventory's StockAvailability over gRPC with the caller's token, a deadline, and a circuit breaker
 * (AM-58). Timeouts and transport failures count against the breaker and answer UNKNOWN; while the breaker is
 * open no call is made at all. Authorization and argument errors are not Inventory being down: they neither
 * count nor fall back.
 */
public class InventoryGrpcAdapter implements StockAvailability {

	private static final Logger LOG = LoggerFactory.getLogger(InventoryGrpcAdapter.class);
	static final Metadata.Key<String> AUTHORIZATION =
			Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
	static final Set<io.grpc.Status.Code> CALLER_ERRORS =
			Set.of(io.grpc.Status.Code.UNAUTHENTICATED, io.grpc.Status.Code.PERMISSION_DENIED, io.grpc.Status.Code.INVALID_ARGUMENT);

	private final StockAvailabilityGrpc.StockAvailabilityBlockingStub stub;
	private final Duration timeout;
	private final CircuitBreaker circuitBreaker;

	public InventoryGrpcAdapter(Channel channel, Duration timeout, CircuitBreaker circuitBreaker) {
		this.stub = StockAvailabilityGrpc.newBlockingStub(channel);
		this.timeout = timeout;
		this.circuitBreaker = circuitBreaker;
	}

	@Override
	public Result check(String bearerToken, List<Item> items) {
		CheckAvailabilityRequest.Builder request = CheckAvailabilityRequest.newBuilder();
		items.forEach(item -> request.addItems(ItemRequest.newBuilder()
				.setProductId(item.productId().toString())
				.setQuantity(item.quantity().toPlainString())));
		CheckAvailabilityResponse response;
		try {
			response = circuitBreaker.executeSupplier(() -> stub
					.withDeadlineAfter(timeout.toMillis(), TimeUnit.MILLISECONDS)
					.withCallCredentials(bearer(bearerToken))
					.checkAvailability(request.build()));
		} catch (CallNotPermittedException open) {
			return fallback(items);
		} catch (StatusRuntimeException exception) {
			io.grpc.Status.Code code = exception.getStatus().getCode();
			if (code == io.grpc.Status.Code.UNAUTHENTICATED || code == io.grpc.Status.Code.PERMISSION_DENIED) {
				throw new AccessDeniedException("Inventory refused the caller.");
			}
			if (code == io.grpc.Status.Code.INVALID_ARGUMENT) {
				throw new IllegalArgumentException("Inventory rejected the request: " + exception.getStatus());
			}
			LOG.warn("Inventory availability failed ({}); answering UNKNOWN.", code);
			return fallback(items);
		}
		List<com.vengaveci.contracts.inventory.v1.ItemAvailability> answered = response.getItemsList();
		if (answered.size() != items.size()) {
			LOG.warn("Inventory answered {} items for {}; answering UNKNOWN.", answered.size(), items.size());
			return fallback(items);
		}
		List<StockAvailability.ItemAvailability> result = new ArrayList<>();
		for (int index = 0; index < items.size(); index++) {
			com.vengaveci.contracts.inventory.v1.ItemAvailability item = answered.get(index);
			result.add(new StockAvailability.ItemAvailability(
					UUID.fromString(item.getProductId()),
					new BigDecimal(item.getOnHand()),
					item.getAvailable() ? StockAvailability.Status.AVAILABLE : StockAvailability.Status.INSUFFICIENT));
		}
		return new Result(Source.INVENTORY, result);
	}

	private static Result fallback(List<Item> items) {
		return new Result(Source.FALLBACK, items.stream()
				.map(item -> new StockAvailability.ItemAvailability(item.productId(), null,
						StockAvailability.Status.UNKNOWN))
				.toList());
	}

	private static CallCredentials bearer(String token) {
		return new CallCredentials() {
			@Override
			public void applyRequestMetadata(RequestInfo requestInfo, Executor executor, MetadataApplier applier) {
				Metadata metadata = new Metadata();
				metadata.put(AUTHORIZATION, "Bearer " + token);
				applier.apply(metadata);
			}
		};
	}
}
