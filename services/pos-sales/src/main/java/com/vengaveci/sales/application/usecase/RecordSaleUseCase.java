package com.vengaveci.sales.application.usecase;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.vengaveci.sales.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.sales.application.exception.PriceMismatchException;
import com.vengaveci.sales.application.exception.ProductNotForSaleException;
import com.vengaveci.sales.application.port.out.CatalogPrices;
import com.vengaveci.sales.application.port.out.CatalogPrices.CatalogProduct;
import com.vengaveci.sales.application.port.out.SalesRepository;
import com.vengaveci.sales.domain.Sale;
import com.vengaveci.sales.domain.SaleIds;
import com.vengaveci.sales.domain.SaleLine;
import com.vengaveci.sales.domain.SaleStatus;

@Service
public class RecordSaleUseCase {

	public static final String EVENT_TYPE = "SaleRecorded.v1";
	public static final String PRODUCER = "pos-sales";

	private final SalesRepository sales;
	private final CatalogPrices catalog;
	private final Clock clock;

	public RecordSaleUseCase(SalesRepository sales, CatalogPrices catalog, Clock clock) {
		this.sales = sales;
		this.catalog = catalog;
		this.clock = clock;
	}

	/**
	 * Prices every line from the catalog, rejects a client price that differs, and stores the sale with its
	 * idempotency record and SaleRecorded.v1 in one DynamoDB transaction. A repeated key with the same request
	 * returns the first sale without reading the catalog again.
	 */
	public SaleResult record(
			UUID tenantId,
			String actorSubject,
			String correlationId,
			String bearerToken,
			String idempotencyKey,
			NewSale request) {
		String requestHash = requestHash(request);
		var replay = replay(tenantId, idempotencyKey, requestHash);
		if (replay != null) {
			return replay;
		}

		Set<UUID> productIds = new LinkedHashSet<>();
		request.lines().forEach(line -> productIds.add(line.productId()));
		Map<UUID, CatalogProduct> products = catalog.find(bearerToken, productIds);

		List<String> notForSale = new ArrayList<>();
		List<String> mismatched = new ArrayList<>();
		List<SaleLine> lines = new ArrayList<>();
		for (int index = 0; index < request.lines().size(); index++) {
			NewSale.Line line = request.lines().get(index);
			CatalogProduct product = products.get(line.productId());
			if (product == null || !product.published()) {
				notForSale.add("items[" + index + "].productId");
				continue;
			}
			if (product.priceCents() != line.clientUnitPriceCents()) {
				mismatched.add("items[" + index + "].clientUnitPriceCents");
				continue;
			}
			lines.add(SaleLine.priced(product.productId(), product.name(), line.quantity(), product.priceCents()));
		}
		if (!notForSale.isEmpty()) {
			throw new ProductNotForSaleException(notForSale);
		}
		if (!mismatched.isEmpty()) {
			throw new PriceMismatchException(mismatched);
		}

		Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
		Sale sale = new Sale(
				SaleIds.next(now),
				tenantId,
				request.storeId(),
				SaleStatus.RECORDED,
				request.paymentMethod(),
				lines,
				lines.stream().mapToLong(SaleLine::lineTotalCents).sum(),
				actorSubject,
				correlationId,
				request.clientOccurredAt() == null ? null : request.clientOccurredAt().truncatedTo(ChronoUnit.MILLIS),
				now);
		if (sales.save(sale, idempotencyKey, requestHash, saleRecorded(sale))) {
			return new SaleResult(sale, false);
		}
		// Another request with the same key won the race; answer as a replay of that one.
		var winner = replay(tenantId, idempotencyKey, requestHash);
		if (winner == null) {
			throw new IllegalStateException("The conflicting sale is not visible.");
		}
		return winner;
	}

	private SaleResult replay(UUID tenantId, String idempotencyKey, String requestHash) {
		return sales.findIdempotencyRecord(tenantId, idempotencyKey)
				.map(record -> {
					if (!record.requestHash().equals(requestHash)) {
						throw new IdempotencyKeyReusedException();
					}
					Sale stored = sales.findSale(tenantId, record.saleId())
							.orElseThrow(() -> new IllegalStateException("The idempotent sale is not visible."));
					return new SaleResult(stored, true);
				})
				.orElse(null);
	}

	static Map<String, Object> saleRecorded(Sale sale) {
		List<Map<String, Object>> lines = new ArrayList<>();
		for (SaleLine line : sale.lines()) {
			Map<String, Object> value = new LinkedHashMap<>();
			value.put("productId", line.productId().toString());
			value.put("quantity", line.quantity().toPlainString());
			value.put("unitPriceCents", line.unitPriceCents());
			value.put("lineTotalCents", line.lineTotalCents());
			lines.add(value);
		}
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("saleId", sale.id().toString());
		payload.put("storeId", sale.storeId() == null ? null : sale.storeId().toString());
		payload.put("paymentMethod", sale.paymentMethod().name());
		payload.put("totalCents", sale.totalCents());
		payload.put("occurredAt", sale.occurredAt().toString());
		payload.put("lines", lines);

		Map<String, Object> envelope = new LinkedHashMap<>();
		envelope.put("eventId", UUID.randomUUID().toString());
		envelope.put("eventType", EVENT_TYPE);
		envelope.put("schemaVersion", 1);
		envelope.put("occurredAt", sale.occurredAt().toString());
		envelope.put("tenantId", sale.tenantId().toString());
		envelope.put("aggregateType", "Sale");
		envelope.put("aggregateId", sale.id().toString());
		envelope.put("correlationId", sale.correlationId());
		envelope.put("causationId", null);
		envelope.put("producer", PRODUCER);
		envelope.put("payload", payload);
		return envelope;
	}

	/** SHA-256 of the request in a fixed form, so 2.5 and 2.500 hash the same. */
	static String requestHash(NewSale request) {
		StringBuilder canonical = new StringBuilder()
				.append(request.storeId()).append('|')
				.append(request.paymentMethod()).append('|')
				.append(request.clientOccurredAt() == null ? "" : request.clientOccurredAt().truncatedTo(ChronoUnit.MILLIS))
				.append('|');
		for (NewSale.Line line : request.lines()) {
			BigDecimal quantity = line.quantity().stripTrailingZeros();
			canonical.append(line.productId()).append(',')
					.append(quantity.toPlainString()).append(',')
					.append(line.clientUnitPriceCents()).append(';');
		}
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available.", exception);
		}
	}
}
