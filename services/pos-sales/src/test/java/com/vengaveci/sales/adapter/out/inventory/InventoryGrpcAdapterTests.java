package com.vengaveci.sales.adapter.out.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import com.vengaveci.contracts.inventory.v1.CheckAvailabilityRequest;
import com.vengaveci.contracts.inventory.v1.CheckAvailabilityResponse;
import com.vengaveci.contracts.inventory.v1.ItemAvailability;
import com.vengaveci.contracts.inventory.v1.StockAvailabilityGrpc;
import com.vengaveci.sales.application.port.out.StockAvailability;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;

/** The adapter against an in-process Inventory: token forwarding, deadline, circuit breaker and fallback. */
class InventoryGrpcAdapterTests {

	private static final UUID RICE = UUID.randomUUID();
	private static final UUID BREAD = UUID.randomUUID();

	private final List<String> authorizations = new CopyOnWriteArrayList<>();
	private final AtomicInteger calls = new AtomicInteger();
	private volatile Behavior behavior = Behavior.ANSWER;
	private Server server;
	private ManagedChannel channel;
	private CircuitBreaker breaker;
	private InventoryGrpcAdapter adapter;

	private enum Behavior { ANSWER, SLOW, UNAVAILABLE, DENIED }

	@BeforeEach
	void start() throws Exception {
		String name = InProcessServerBuilder.generateName();
		ServerInterceptor captureToken = new ServerInterceptor() {
			@Override
			public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
					ServerCallHandler<Q, R> next) {
				authorizations.add(headers.get(InventoryGrpcAdapter.AUTHORIZATION));
				return next.startCall(call, headers);
			}
		};
		server = InProcessServerBuilder.forName(name).directExecutor()
				.addService(ServerInterceptors.intercept(new FakeInventory(), captureToken)).build().start();
		channel = InProcessChannelBuilder.forName(name).build();
		breaker = new InventoryGrpcConfiguration().inventoryCircuitBreaker(50, 4, Duration.ofSeconds(30));
		adapter = new InventoryGrpcAdapter(channel, Duration.ofMillis(200), breaker);
	}

	@AfterEach
	void stop() {
		channel.shutdownNow();
		server.shutdownNow();
	}

	private StockAvailability.Result check() {
		return adapter.check("token-1", List.of(
				new StockAvailability.Item(RICE, new BigDecimal("2.000")),
				new StockAvailability.Item(BREAD, new BigDecimal("1.000"))));
	}

	@Test
	void mapsInventorysAnswerAndForwardsTheCallersToken() {
		StockAvailability.Result result = check();
		assertEquals(StockAvailability.Source.INVENTORY, result.source());
		assertEquals(new StockAvailability.ItemAvailability(RICE, new BigDecimal("5.000"),
				StockAvailability.Status.AVAILABLE), result.items().get(0));
		assertEquals(StockAvailability.Status.INSUFFICIENT, result.items().get(1).status());
		assertEquals(List.of("Bearer token-1"), authorizations);
	}

	@Test
	void aSlowInventoryHitsTheDeadlineAndAnswersUnknown() {
		behavior = Behavior.SLOW;
		StockAvailability.Result result = check();
		assertEquals(StockAvailability.Source.FALLBACK, result.source());
		assertEquals(StockAvailability.Status.UNKNOWN, result.items().get(0).status());
		assertNull(result.items().get(0).onHand());
	}

	@Test
	void repeatedFailuresOpenTheBreakerAndStopCallingInventory() {
		behavior = Behavior.UNAVAILABLE;
		for (int attempt = 0; attempt < 4; attempt++) {
			assertEquals(StockAvailability.Source.FALLBACK, check().source());
		}
		assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
		int callsWhenOpened = calls.get();
		behavior = Behavior.ANSWER;
		assertEquals(StockAvailability.Source.FALLBACK, check().source());
		assertEquals(callsWhenOpened, calls.get(), "An open breaker makes no call.");
	}

	@Test
	void aRefusedCallerIsAnErrorAndDoesNotCountAgainstTheBreaker() {
		behavior = Behavior.DENIED;
		for (int attempt = 0; attempt < 6; attempt++) {
			assertThrows(AccessDeniedException.class, this::check);
		}
		assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
	}

	private final class FakeInventory extends StockAvailabilityGrpc.StockAvailabilityImplBase {

		@Override
		public void checkAvailability(CheckAvailabilityRequest request,
				StreamObserver<CheckAvailabilityResponse> responses) {
			calls.incrementAndGet();
			switch (behavior) {
				case SLOW -> {
					try {
						Thread.sleep(1_000);
					} catch (InterruptedException exception) {
						Thread.currentThread().interrupt();
					}
				}
				case UNAVAILABLE -> {
					responses.onError(Status.UNAVAILABLE.asRuntimeException());
					return;
				}
				case DENIED -> {
					responses.onError(Status.PERMISSION_DENIED.asRuntimeException());
					return;
				}
				default -> {
				}
			}
			CheckAvailabilityResponse.Builder answer = CheckAvailabilityResponse.newBuilder();
			request.getItemsList().forEach(item -> {
				boolean rice = item.getProductId().equals(RICE.toString());
				answer.addItems(ItemAvailability.newBuilder()
						.setProductId(item.getProductId())
						.setOnHand(rice ? "5.000" : "0.000")
						.setAvailable(rice));
			});
			responses.onNext(answer.build());
			responses.onCompleted();
		}
	}
}
