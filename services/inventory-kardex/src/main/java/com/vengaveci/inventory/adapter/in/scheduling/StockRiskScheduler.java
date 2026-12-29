package com.vengaveci.inventory.adapter.in.scheduling;

import java.time.Clock;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import com.vengaveci.inventory.application.port.out.StockLedgerRepository;
import com.vengaveci.inventory.application.port.out.StockRiskRepository;
import com.vengaveci.inventory.application.port.out.StockRiskRepository.ProductKey;
import com.vengaveci.inventory.application.usecase.DetectStockRiskUseCase;
import com.vengaveci.inventory.domain.SpoilageRiskPolicy;

/**
 * Looks for spoilage risk on a fixed delay (default every 30 minutes). Each product is evaluated in its own
 * transaction, so one bad row never blocks the rest. Off when inventory.risk.enabled is false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "inventory.risk.enabled", havingValue = "true", matchIfMissing = true)
class StockRiskScheduler {

	private static final Logger LOG = LoggerFactory.getLogger(StockRiskScheduler.class);

	private final DetectStockRiskUseCase detect;
	private final TransactionTemplate transaction;

	StockRiskScheduler(
			StockRiskRepository risks,
			StockLedgerRepository ledger,
			Clock clock,
			PlatformTransactionManager transactionManager,
			@Value("${inventory.risk.horizon-days:3}") int horizonDays,
			@Value("${inventory.risk.lookback-days:14}") int lookbackDays) {
		this.detect = new DetectStockRiskUseCase(risks, ledger, new SpoilageRiskPolicy(horizonDays, lookbackDays), clock);
		this.transaction = new TransactionTemplate(transactionManager);
	}

	@Bean
	DetectStockRiskUseCase detectStockRiskUseCase() {
		return detect;
	}

	@Scheduled(initialDelayString = "${inventory.risk.initial-delay:1m}", fixedDelayString = "${inventory.risk.interval:30m}")
	void run() {
		String correlationId = "stock-risk-" + UUID.randomUUID();
		int signals = 0;
		try {
			for (ProductKey product : detect.candidates()) {
				try {
					Integer written = transaction.execute(status -> detect.evaluate(product, correlationId));
					signals += written == null ? 0 : written;
				} catch (DataAccessException | TransactionException exception) {
					LOG.warn("Spoilage risk for product {} of tenant {} could not be evaluated: {}",
							product.productId(), product.tenantId(), exception.getMessage());
				}
			}
		} catch (DataAccessException exception) {
			LOG.warn("Spoilage risk candidates could not be read: {}", exception.getMessage());
			return;
		}
		if (signals > 0) {
			LOG.info("Spoilage risk: {} new signals (correlation {}).", signals, correlationId);
		}
	}
}
