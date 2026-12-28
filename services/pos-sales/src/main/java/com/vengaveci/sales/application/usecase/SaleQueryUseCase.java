package com.vengaveci.sales.application.usecase;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.vengaveci.sales.application.exception.SaleNotFoundException;
import com.vengaveci.sales.application.port.out.SalesRepository;
import com.vengaveci.sales.domain.Sale;
import com.vengaveci.sales.domain.SalePage;

@Service
public class SaleQueryUseCase {

	private final SalesRepository sales;

	public SaleQueryUseCase(SalesRepository sales) {
		this.sales = sales;
	}

	/** A sale of another tenant is indistinguishable from a missing one. */
	public Sale get(UUID tenantId, UUID saleId) {
		return sales.findSale(tenantId, saleId).orElseThrow(SaleNotFoundException::new);
	}

	public SalePage list(UUID tenantId, UUID after, int limit) {
		return sales.findSales(tenantId, after, limit);
	}
}
