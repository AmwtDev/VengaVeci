package com.vengaveci.storefront.application.policy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.vengaveci.storefront.domain.OrdersOperation;

class OrdersAccessPolicyTests {

	@Test
	void customersPlaceAndReadOrdersAndStaffReadAndMoveThem() {
		assertTrue(OrdersAccessPolicy.permits(List.of("CUSTOMER"), OrdersOperation.PLACE_ORDER));
		assertTrue(OrdersAccessPolicy.permits(List.of("CUSTOMER"), OrdersOperation.READ_ORDER));
		assertTrue(OrdersAccessPolicy.permits(List.of("CUSTOMER"), OrdersOperation.LIST_ORDERS));
		assertFalse(OrdersAccessPolicy.permits(List.of("CUSTOMER"), OrdersOperation.CHANGE_ORDER_STATUS));
		for (String staff : List.of("OWNER", "CASHIER")) {
			assertFalse(OrdersAccessPolicy.permits(List.of(staff), OrdersOperation.PLACE_ORDER), staff);
			assertTrue(OrdersAccessPolicy.permits(List.of(staff), OrdersOperation.READ_ORDER), staff);
			assertTrue(OrdersAccessPolicy.permits(List.of(staff), OrdersOperation.LIST_ORDERS), staff);
			assertTrue(OrdersAccessPolicy.permits(List.of(staff), OrdersOperation.CHANGE_ORDER_STATUS), staff);
			assertTrue(OrdersAccessPolicy.isStaff(List.of(staff)), staff);
		}
		assertFalse(OrdersAccessPolicy.isStaff(List.of("CUSTOMER")));
	}

	@Test
	void adminSaasAndNoRoleAreDenied() {
		for (OrdersOperation operation : OrdersOperation.values()) {
			for (List<String> roles : List.of(List.of("ADMIN_SAAS"), List.of("COURIER"), List.<String>of())) {
				assertFalse(OrdersAccessPolicy.permits(roles, operation), roles + " " + operation);
			}
		}
	}
}
