package com.vengaveci.sales.application.usecase;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.sales.application.port.out.SalesRepository;
import com.vengaveci.sales.domain.Sale;
import com.vengaveci.sales.domain.SalePage;

/** Sales store fake with the DynamoDB adapter's tenant scoping and ordering. */
class InMemorySales implements SalesRepository {

	final Map<String, IdempotencyRecord> idempotency = new HashMap<>();
	final Map<UUID, Sale> sales = new HashMap<>();
	final List<Map<String, Object>> outbox = new ArrayList<>();
	/** When set, the next save loses a race to this record, as a concurrent request would. */
	IdempotencyRecord concurrentWinner;
	Sale concurrentSale;

	@Override
	public boolean save(Sale sale, String idempotencyKey, String requestHash, Map<String, Object> outboxEnvelope) {
		String key = sale.tenantId() + "/" + idempotencyKey;
		if (concurrentWinner != null) {
			idempotency.put(key, concurrentWinner);
			sales.put(concurrentSale.id(), concurrentSale);
			concurrentWinner = null;
			return false;
		}
		if (idempotency.containsKey(key)) {
			return false;
		}
		idempotency.put(key, new IdempotencyRecord(sale.id(), requestHash));
		sales.put(sale.id(), sale);
		outbox.add(outboxEnvelope);
		return true;
	}

	@Override
	public Optional<IdempotencyRecord> findIdempotencyRecord(UUID tenantId, String idempotencyKey) {
		return Optional.ofNullable(idempotency.get(tenantId + "/" + idempotencyKey));
	}

	@Override
	public Optional<Sale> findSale(UUID tenantId, UUID saleId) {
		return Optional.ofNullable(sales.get(saleId)).filter(sale -> sale.tenantId().equals(tenantId));
	}

	@Override
	public SalePage findSales(UUID tenantId, UUID after, int limit) {
		List<Sale> matching = sales.values().stream()
				.filter(sale -> sale.tenantId().equals(tenantId))
				.filter(sale -> after == null || sale.id().toString().compareTo(after.toString()) < 0)
				.sorted(Comparator.comparing((Sale sale) -> sale.id().toString()).reversed())
				.toList();
		List<Sale> page = matching.stream().limit(limit).toList();
		return new SalePage(page, matching.size() > limit ? page.get(page.size() - 1).id().toString() : null);
	}
}
