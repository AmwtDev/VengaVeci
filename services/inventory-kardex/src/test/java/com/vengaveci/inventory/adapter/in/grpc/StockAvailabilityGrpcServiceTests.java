package com.vengaveci.inventory.adapter.in.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import com.vengaveci.contracts.inventory.v1.CheckAvailabilityRequest;
import com.vengaveci.contracts.inventory.v1.CheckAvailabilityResponse;
import com.vengaveci.contracts.inventory.v1.ItemRequest;
import com.vengaveci.contracts.inventory.v1.StockAvailabilityGrpc;
import com.vengaveci.inventory.application.usecase.StockQueryUseCase;
import com.vengaveci.inventory.domain.Balance;

import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;

class StockAvailabilityGrpcServiceTests {

	private static final UUID TENANT = UUID.randomUUID();
	private static final UUID RICE = UUID.randomUUID();

	private final StockQueryUseCase stockQuery = mock(StockQueryUseCase.class);
	private final JwtDecoder decoder = mock(JwtDecoder.class);
	private Server server;
	private ManagedChannel channel;

	@BeforeEach
	void start() throws Exception {
		String name = InProcessServerBuilder.generateName();
		server = InProcessServerBuilder.forName(name).directExecutor()
				.addService(ServerInterceptors.intercept(new StockAvailabilityGrpcService(stockQuery),
						new GrpcAuthInterceptor(decoder)))
				.build().start();
		channel = InProcessChannelBuilder.forName(name).directExecutor().build();
		when(decoder.decode("cashier")).thenReturn(jwt("CASHIER", TENANT.toString()));
		when(decoder.decode("customer")).thenReturn(jwt("CUSTOMER", TENANT.toString()));
		when(decoder.decode("bad")).thenThrow(new JwtException("bad token"));
	}

	@AfterEach
	void stop() {
		channel.shutdownNow();
		server.shutdownNow();
	}

	@Test
	void answersOnHandPerRequestedLineInOrderAndTreatsUnknownProductsAsZero() {
		UUID unknown = UUID.randomUUID();
		when(stockQuery.balances(eq(TENANT), any()))
				.thenReturn(List.of(new Balance(RICE, new BigDecimal("4.000"), Instant.now())));
		CheckAvailabilityResponse response = stub("cashier").checkAvailability(request(
				item(RICE, "4"), item(unknown, "0.5"), item(RICE, "4.001")));
		assertEquals(3, response.getItemsCount());
		assertEquals("4.000", response.getItems(0).getOnHand());
		assertEquals(true, response.getItems(0).getAvailable());
		assertEquals(unknown.toString(), response.getItems(1).getProductId());
		assertEquals("0.000", response.getItems(1).getOnHand());
		assertEquals(false, response.getItems(1).getAvailable());
		assertEquals(false, response.getItems(2).getAvailable());
	}

	@Test
	void rejectsMissingOrInvalidTokensAndRolesWithoutReadingStock() {
		assertStatus(Status.Code.UNAUTHENTICATED, () -> StockAvailabilityGrpc.newBlockingStub(channel)
				.checkAvailability(request(item(RICE, "1"))));
		assertStatus(Status.Code.UNAUTHENTICATED, () -> stub("bad").checkAvailability(request(item(RICE, "1"))));
		assertStatus(Status.Code.PERMISSION_DENIED,
				() -> stub("customer").checkAvailability(request(item(RICE, "1"))));
		verifyNoInteractions(stockQuery);
	}

	@Test
	void rejectsInvalidItems() {
		assertStatus(Status.Code.INVALID_ARGUMENT, () -> stub("cashier").checkAvailability(request()));
		assertStatus(Status.Code.INVALID_ARGUMENT, () -> stub("cashier").checkAvailability(
				request(ItemRequest.newBuilder().setProductId("rice").setQuantity("1").build())));
		assertStatus(Status.Code.INVALID_ARGUMENT, () -> stub("cashier").checkAvailability(request(item(RICE, "0"))));
		assertStatus(Status.Code.INVALID_ARGUMENT, () -> stub("cashier").checkAvailability(request(item(RICE, "x"))));
		CheckAvailabilityRequest.Builder tooMany = CheckAvailabilityRequest.newBuilder();
		for (int index = 0; index <= StockAvailabilityGrpcService.MAX_ITEMS; index++) {
			tooMany.addItems(item(RICE, "1"));
		}
		assertStatus(Status.Code.INVALID_ARGUMENT, () -> stub("cashier").checkAvailability(tooMany.build()));
		verifyNoInteractions(stockQuery);
	}

	private StockAvailabilityGrpc.StockAvailabilityBlockingStub stub(String token) {
		Metadata headers = new Metadata();
		headers.put(GrpcAuthInterceptor.AUTHORIZATION, "Bearer " + token);
		return StockAvailabilityGrpc.newBlockingStub(channel)
				.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
	}

	private static Jwt jwt(String role, String tenant) {
		return Jwt.withTokenValue("t").header("alg", "none").subject("user")
				.claim("tenant_id", tenant)
				.claim("realm_access", Map.of("roles", List.of(role)))
				.build();
	}

	private static ItemRequest item(UUID productId, String quantity) {
		return ItemRequest.newBuilder().setProductId(productId.toString()).setQuantity(quantity).build();
	}

	private static CheckAvailabilityRequest request(ItemRequest... items) {
		return CheckAvailabilityRequest.newBuilder().addAllItems(List.of(items)).build();
	}

	private static void assertStatus(Status.Code expected, Runnable call) {
		assertEquals(expected, assertThrows(StatusRuntimeException.class, call::run).getStatus().getCode());
	}
}
