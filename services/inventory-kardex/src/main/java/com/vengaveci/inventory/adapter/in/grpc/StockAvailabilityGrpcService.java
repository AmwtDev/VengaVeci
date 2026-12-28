package com.vengaveci.inventory.adapter.in.grpc;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.vengaveci.contracts.inventory.v1.CheckAvailabilityRequest;
import com.vengaveci.contracts.inventory.v1.CheckAvailabilityResponse;
import com.vengaveci.contracts.inventory.v1.ItemAvailability;
import com.vengaveci.contracts.inventory.v1.ItemRequest;
import com.vengaveci.contracts.inventory.v1.StockAvailabilityGrpc;
import com.vengaveci.inventory.application.usecase.StockQueryUseCase;
import com.vengaveci.inventory.domain.Balance;
import com.vengaveci.inventory.domain.Quantities;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

/** gRPC StockAvailability (contracts/proto/vengaveci/inventory/v1/stock_availability.proto, AM-51). */
class StockAvailabilityGrpcService extends StockAvailabilityGrpc.StockAvailabilityImplBase {

	static final int MAX_ITEMS = 100;
	private static final BigDecimal MAX_QUANTITY = new BigDecimal("1000000");

	private final StockQueryUseCase stockQuery;

	StockAvailabilityGrpcService(StockQueryUseCase stockQuery) {
		this.stockQuery = stockQuery;
	}

	@Override
	public void checkAvailability(
			CheckAvailabilityRequest request, StreamObserver<CheckAvailabilityResponse> responses) {
		UUID tenantId = GrpcCaller.TENANT.get();
		if (request.getItemsCount() < 1 || request.getItemsCount() > MAX_ITEMS) {
			responses.onError(invalid("items must hold 1 to " + MAX_ITEMS + " entries."));
			return;
		}
		Set<UUID> productIds = new LinkedHashSet<>();
		BigDecimal[] quantities = new BigDecimal[request.getItemsCount()];
		UUID[] ids = new UUID[request.getItemsCount()];
		for (int index = 0; index < request.getItemsCount(); index++) {
			ItemRequest item = request.getItems(index);
			try {
				ids[index] = uuid(item.getProductId());
				quantities[index] = quantity(item.getQuantity());
			} catch (IllegalArgumentException exception) {
				responses.onError(invalid("items[" + index + "]: " + exception.getMessage()));
				return;
			}
			productIds.add(ids[index]);
		}
		Map<UUID, BigDecimal> onHand = stockQuery.balances(tenantId, productIds).stream()
				.collect(Collectors.toMap(Balance::productId, Balance::onHand, (first, second) -> first));
		CheckAvailabilityResponse.Builder response = CheckAvailabilityResponse.newBuilder();
		Function<UUID, BigDecimal> stock = id -> onHand.getOrDefault(id, Quantities.normalize(BigDecimal.ZERO));
		for (int index = 0; index < ids.length; index++) {
			BigDecimal available = stock.apply(ids[index]);
			response.addItems(ItemAvailability.newBuilder()
					.setProductId(ids[index].toString())
					.setOnHand(available.setScale(Quantities.SCALE, RoundingMode.UNNECESSARY).toPlainString())
					.setAvailable(available.compareTo(quantities[index]) >= 0));
		}
		responses.onNext(response.build());
		responses.onCompleted();
	}

	private static UUID uuid(String value) {
		try {
			UUID parsed = UUID.fromString(value);
			if (!parsed.toString().equalsIgnoreCase(value)) {
				throw new IllegalArgumentException("product_id is not a UUID.");
			}
			return parsed;
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("product_id is not a UUID.");
		}
	}

	private static BigDecimal quantity(String value) {
		try {
			BigDecimal quantity = new BigDecimal(value).setScale(Quantities.SCALE, RoundingMode.UNNECESSARY);
			if (quantity.signum() <= 0 || quantity.compareTo(MAX_QUANTITY) > 0) {
				throw new IllegalArgumentException("quantity is out of range.");
			}
			return quantity;
		} catch (NumberFormatException | ArithmeticException exception) {
			throw new IllegalArgumentException("quantity is not a decimal with up to three places.");
		}
	}

	private static io.grpc.StatusRuntimeException invalid(String description) {
		return Status.INVALID_ARGUMENT.withDescription(description).asRuntimeException();
	}
}
