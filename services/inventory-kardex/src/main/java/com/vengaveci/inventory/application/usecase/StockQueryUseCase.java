package com.vengaveci.inventory.application.usecase;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.inventory.application.port.out.StockLedgerRepository;
import com.vengaveci.inventory.domain.Balance;
import com.vengaveci.inventory.domain.KardexPage;
import com.vengaveci.inventory.domain.Movement;
import com.vengaveci.inventory.domain.Quantities;

@Service
public class StockQueryUseCase {

	public static final int MAX_BALANCES = 500;

	private final StockLedgerRepository ledger;

	public StockQueryUseCase(StockLedgerRepository ledger) {
		this.ledger = ledger;
	}

	/** One page of a product's ledger in the caller's tenant, newest first. Unknown products have no movements. */
	@Transactional(readOnly = true)
	public KardexPage kardex(UUID tenantId, UUID productId, Long cursor, int limit) {
		List<Movement> movements = ledger.findMovements(tenantId, productId, cursor, limit + 1);
		Long nextCursor = null;
		if (movements.size() > limit) {
			movements = movements.subList(0, limit);
			nextCursor = movements.get(limit - 1).sequence();
		}
		BigDecimal onHand = ledger.findBalance(tenantId, productId)
				.map(Balance::onHand)
				.orElse(Quantities.normalize(BigDecimal.ZERO));
		return new KardexPage(productId, onHand, movements, nextCursor);
	}

	@Transactional(readOnly = true)
	public List<Balance> balances(UUID tenantId, Collection<UUID> productIds) {
		return ledger.findBalances(tenantId, productIds, MAX_BALANCES);
	}
}
