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
public class ApplyWasteUseCase {

	public static final String EVENT_TYPE = "WasteRecorded.v1";
	public static final String REFERENCE_TYPE = "WASTE_RECORD";

	private final StockLedgerRepository ledger;
	private final Clock clock;

	public ApplyWasteUseCase(StockLedgerRepository ledger, Clock clock) {
		this.ledger = ledger;
		this.clock = clock;
	}

	/**
	 * Lowers the stock of each product written off with one WASTE movement and records the event as processed,
	 * all in one transaction (AM-67). Returns false, changing nothing, for an event already applied. Items of the
	 * same product are added together, and products are applied in ID order, as for sales, so a waste event and
	 * a sale event never wait on each other's balance locks in a cycle.
	 */
	@Transactional
	public boolean apply(WasteRecordedEvent event) {
		if (!ledger.markEventProcessed(event.eventId(), event.tenantId(), EVENT_TYPE, clock.instant())) {
			return false;
		}
		Map<UUID, BigDecimal> wasteByProduct = new LinkedHashMap<>();
		event.items().forEach(item -> wasteByProduct.merge(item.productId(), item.quantity(), BigDecimal::add));
		wasteByProduct.entrySet().stream()
				.sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
				.forEach(waste -> ledger.applyMovement(
						event.tenantId(),
						waste.getKey(),
						MovementType.WASTE,
						waste.getValue().negate(),
						REFERENCE_TYPE,
						event.wasteId().toString(),
						event.occurredAt(),
						event.correlationId()));
		return true;
	}
}
