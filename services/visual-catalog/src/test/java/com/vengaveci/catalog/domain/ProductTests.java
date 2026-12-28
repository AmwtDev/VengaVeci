package com.vengaveci.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class ProductTests {

	private static Product draft(long priceCents) {
		return Product.create(
				UUID.randomUUID(), null, "GROCERIES", "Arroz", null, UnitOfMeasure.PACKAGE, priceCents);
	}

	@Test
	void newProductStartsAsDraftAndPublicationRequiresAPriceAboveZero() {
		assertEquals(ProductStatus.DRAFT, draft(125).status());
		assertEquals(ProductStatus.PUBLISHED, draft(125).publish().status());
		assertThrows(ProductNotReadyException.class, () -> draft(0).publish());
	}

	@Test
	void publishedProductCannotBePublishedAgainAndDraftCannotBeWithdrawn() {
		Product published = draft(125).publish();
		assertThrows(InvalidStateTransitionException.class, published::publish);
		assertEquals(ProductStatus.DRAFT, published.withdraw().status());
		assertThrows(InvalidStateTransitionException.class, () -> draft(125).withdraw());
	}

	@Test
	void updateChangesOnlySuppliedFieldsAndKeepsTenantAndStatus() {
		Product product = draft(125).publish();
		Product updated = product.update(new ProductPatch(null, "Funda de 2 kg", null, null, 240L));

		assertEquals(product.id(), updated.id());
		assertEquals(product.tenantId(), updated.tenantId());
		assertEquals("Arroz", updated.name());
		assertEquals("Funda de 2 kg", updated.description());
		assertEquals(240L, updated.priceCents());
		assertEquals(ProductStatus.PUBLISHED, updated.status());
	}

	@Test
	void priceMustBeNonNegativeIntegerCentsWithinTheLimit() {
		assertThrows(IllegalArgumentException.class, () -> draft(-1));
		assertThrows(IllegalArgumentException.class, () -> draft(Product.MAX_PRICE_CENTS + 1));
		assertEquals(Product.MAX_PRICE_CENTS, draft(Product.MAX_PRICE_CENTS).priceCents());
	}
}
