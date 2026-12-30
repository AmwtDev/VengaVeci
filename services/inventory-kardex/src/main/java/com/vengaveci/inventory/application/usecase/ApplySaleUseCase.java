package com.vengaveci.inventory.application.usecase;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.inventory.application.port.out.StockLedgerRepository;
import com.vengaveci.inventory.domain.MovementType;

@Service
public class ApplySaleUseCase {

	public static final String EVENT_TYPE = "SaleRecorded.v1";
	public static final String REFERENCE_TYPE = "SALE";

	private final StockLedgerRepository ledger;
	private final Clock clock;

	public ApplySaleUseCase(StockLedgerRepository ledger, Clock clock) {
		this.ledger = ledger;
		this.clock = clock;
	}

	/**
	 * Lowers the stock of each sold product with one SALE movement and records the event as processed, all in
	 * one transaction. Returns false, changing nothing, for an event already applied (a redelivery). Lines of the
	 * same product are added together, and products are applied in ID order so two events never wait on each
	 * other's balance locks.
	 */
	@Transactional
	public boolean apply(SaleRecordedEvent event) {
		if (!ledger.markEventProcessed(event.eventId(), event.tenantId(), EVENT_TYPE, clock.instant())) {
			return false;
		}
		Map<UUID, BigDecimal> soldByProduct = new LinkedHashMap<>();
		event.lines().forEach(line -> soldByProduct.merge(line.productId(), line.quantity(), BigDecimal::add));
		soldByProduct.entrySet().stream()
				.sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
				.forEach(sold -> ledger.applyMovement(
						event.tenantId(),
						sold.getKey(),
						MovementType.SALE,
						sold.getValue().negate(),
						REFERENCE_TYPE,
						event.saleId().toString(),
						event.occurredAt(),
						event.correlationId()));
		return true;
	}
}
