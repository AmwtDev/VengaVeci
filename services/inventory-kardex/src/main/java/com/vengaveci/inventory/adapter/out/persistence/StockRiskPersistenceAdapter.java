package com.vengaveci.inventory.adapter.out.persistence;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.inventory.application.port.out.StockRiskRepository;
import com.vengaveci.inventory.domain.SpoilageRiskPolicy.Lot;
import com.vengaveci.inventory.domain.SpoilageRiskPolicy.ProductStock;

/** The scheduled job reads across tenants; every row it reads or writes keeps its own tenant_id. */
@Repository
public class StockRiskPersistenceAdapter implements StockRiskRepository {

	private final JdbcTemplate jdbc;

	public StockRiskPersistenceAdapter(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<ProductKey> findProductsWithLotsExpiring(LocalDate from, LocalDate until) {
		return jdbc.query("""
				SELECT DISTINCT l.tenant_id, l.product_id
				FROM inventory_lot l
				JOIN inventory_balance b ON b.tenant_id = l.tenant_id AND b.product_id = l.product_id
				WHERE l.expires_on BETWEEN ? AND ?
				  AND b.on_hand > 0
				ORDER BY l.tenant_id, l.product_id
				""",
				(row, index) -> new ProductKey(row.getObject("tenant_id", UUID.class), row.getObject("product_id", UUID.class)),
				Date.valueOf(from), Date.valueOf(until));
	}

	@Override
	public ProductStock loadProductStock(UUID tenantId, UUID productId, Instant salesSince) {
		BigDecimal onHand = jdbc.query(
				"SELECT on_hand FROM inventory_balance WHERE tenant_id = ? AND product_id = ?",
				(row, index) -> row.getBigDecimal("on_hand"), tenantId, productId).stream().findFirst()
				.orElse(BigDecimal.ZERO);
		BigDecimal sold = jdbc.queryForObject("""
				SELECT COALESCE(-SUM(quantity_delta), 0)
				FROM inventory_movement
				WHERE tenant_id = ? AND product_id = ? AND movement_type = 'SALE' AND occurred_at >= ?
				""", BigDecimal.class, tenantId, productId, Timestamp.from(salesSince));
		List<Lot> lots = jdbc.query("""
				SELECT id, quantity_received, unit_cost_cents, expires_on, received_at
				FROM inventory_lot
				WHERE tenant_id = ? AND product_id = ?
				""",
				(row, index) -> new Lot(
						row.getObject("id", UUID.class),
						row.getBigDecimal("quantity_received"),
						row.getLong("unit_cost_cents"),
						row.getObject("expires_on", LocalDate.class),
						row.getTimestamp("received_at").toInstant()),
				tenantId, productId);
		return new ProductStock(tenantId, productId, onHand, sold, lots);
	}

	@Override
	public boolean recordSignal(UUID tenantId, UUID lotId, LocalDate detectedOn, UUID eventId, Instant recordedAt) {
		return jdbc.update("""
				INSERT INTO stock_risk_signal (tenant_id, lot_id, detected_on, event_id, recorded_at)
				VALUES (?, ?, ?, ?, ?)
				ON CONFLICT (tenant_id, lot_id, detected_on) DO NOTHING
				""", tenantId, lotId, Date.valueOf(detectedOn), eventId, Timestamp.from(recordedAt)) == 1;
	}
}
