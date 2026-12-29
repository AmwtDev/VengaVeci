package com.vengaveci.inventory.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * RF-11: a lot is at spoilage risk when the stock it still holds will not sell before it expires.
 *
 * <ul>
 * <li><b>Stock on hand by lot.</b> The shop sells the first-expiring stock first, so the product's balance sits in
 * the lots that expire last. The balance is assigned from the latest expiry backwards; lots without an expiry date
 * count as expiring last. Lots already expired are left out: that stock is waste, not a promotion.</li>
 * <li><b>Turnover.</b> Average daily sales over the lookback window (default 14 days).</li>
 * <li><b>Shelf life.</b> Days left including today. Expected sales until expiry are the average times those days.</li>
 * </ul>
 * The quantity at risk is the lot's stock minus the stock that the lots expiring earlier and the expected sales
 * will take, never below zero. Only lots expiring within the horizon are reported.
 */
public final class SpoilageRiskPolicy {

	private final int horizonDays;
	private final int lookbackDays;

	public SpoilageRiskPolicy(int horizonDays, int lookbackDays) {
		if (horizonDays < 0 || lookbackDays < 1) {
			throw new IllegalArgumentException("horizonDays must be zero or more and lookbackDays at least one.");
		}
		this.horizonDays = horizonDays;
		this.lookbackDays = lookbackDays;
	}

	public int lookbackDays() {
		return lookbackDays;
	}

	public LocalDate lastExpiryInHorizon(LocalDate today) {
		return today.plusDays(horizonDays);
	}

	public List<StockRisk> evaluate(ProductStock stock, LocalDate today) {
		List<Lot> live = stock.lots().stream()
				.filter(lot -> lot.expiresOn() == null || !lot.expiresOn().isBefore(today))
				.sorted(Comparator.comparing(Lot::expiresOn, Comparator.nullsLast(Comparator.naturalOrder()))
						.thenComparing(Lot::receivedAt)
						.reversed())
				.toList();
		BigDecimal averageDailySales = stock.soldInLookback().max(BigDecimal.ZERO)
				.divide(BigDecimal.valueOf(lookbackDays), Quantities.SCALE, RoundingMode.HALF_UP);

		// Walk from the last-expiring lot: each takes what is left of the balance, up to what it received.
		BigDecimal unassigned = stock.onHand().max(BigDecimal.ZERO);
		List<HeldLot> held = new ArrayList<>();
		for (Lot lot : live) {
			BigDecimal inLot = unassigned.min(lot.quantityReceived());
			unassigned = unassigned.subtract(inLot);
			held.add(new HeldLot(lot, inLot));
		}

		// Then walk from the first-expiring lot: expected sales empty the earliest lots first.
		List<StockRisk> risks = new ArrayList<>();
		BigDecimal soldBefore = BigDecimal.ZERO;
		for (HeldLot entry : held.reversed()) {
			Lot lot = entry.lot();
			if (entry.quantity().signum() == 0) {
				continue;
			}
			if (lot.expiresOn() == null || lot.expiresOn().isAfter(lastExpiryInHorizon(today))) {
				break;
			}
			long daysLeft = ChronoUnit.DAYS.between(today, lot.expiresOn()) + 1;
			BigDecimal expectedSales = averageDailySales.multiply(BigDecimal.valueOf(daysLeft));
			BigDecimal salesForThisLot = expectedSales.subtract(soldBefore).max(BigDecimal.ZERO);
			BigDecimal atRisk = entry.quantity().subtract(salesForThisLot).max(BigDecimal.ZERO)
					.setScale(Quantities.SCALE, RoundingMode.DOWN);
			soldBefore = soldBefore.add(entry.quantity());
			if (atRisk.signum() > 0) {
				risks.add(new StockRisk(stock.tenantId(), stock.productId(), lot.lotId(), lot.expiresOn(),
						(int) daysLeft, Quantities.normalize(entry.quantity()), atRisk,
						averageDailySales, lot.unitCostCents()));
			}
		}
		return risks;
	}

	/** One lot of a product as received. */
	public record Lot(UUID lotId, BigDecimal quantityReceived, long unitCostCents, LocalDate expiresOn,
			Instant receivedAt) {
	}

	/** A product's lots, its balance, and how much was sold in the lookback window. */
	public record ProductStock(UUID tenantId, UUID productId, BigDecimal onHand, BigDecimal soldInLookback,
			List<Lot> lots) {

		public ProductStock {
			lots = List.copyOf(lots);
		}
	}

	private record HeldLot(Lot lot, BigDecimal quantity) {
	}
}
