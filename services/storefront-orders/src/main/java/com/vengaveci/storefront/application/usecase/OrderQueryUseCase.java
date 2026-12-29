package com.vengaveci.storefront.application.usecase;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.storefront.application.exception.OrderNotFoundException;
import com.vengaveci.storefront.application.port.out.OrderRepository;
import com.vengaveci.storefront.domain.Page;
import com.vengaveci.storefront.domain.PickupOrder;

/**
 * Who sees an order: the customer who placed it, or staff of the store's tenant (API spec 3.3). Anyone else gets
 * not found, so the existence of other people's orders is not revealed.
 */
@Service
public class OrderQueryUseCase {

	private final OrderRepository orders;
	private final Clock clock;

	public OrderQueryUseCase(OrderRepository orders, Clock clock) {
		this.orders = orders;
		this.clock = clock;
	}

	public Instant now() {
		return clock.instant();
	}

	/** The caller is a customer (tenantId null) or store staff of tenantId. */
	public sealed interface Viewer {
		record Customer(String customerId) implements Viewer {
		}

		record Staff(UUID tenantId) implements Viewer {
		}
	}

	@Transactional(readOnly = true)
	public PickupOrder get(Viewer viewer, UUID orderId) {
		return orders.find(orderId)
				.filter(order -> switch (viewer) {
					case Viewer.Customer customer -> order.customerId().equals(customer.customerId());
					case Viewer.Staff staff -> order.tenantId().equals(staff.tenantId());
				})
				.orElseThrow(OrderNotFoundException::new);
	}

	@Transactional(readOnly = true)
	public Page<PickupOrder> list(Viewer viewer, Long cursor, int limit) {
		return switch (viewer) {
			case Viewer.Customer customer -> orders.listForCustomer(customer.customerId(), cursor, limit);
			case Viewer.Staff staff -> orders.listForTenant(staff.tenantId(), cursor, limit);
		};
	}
}
