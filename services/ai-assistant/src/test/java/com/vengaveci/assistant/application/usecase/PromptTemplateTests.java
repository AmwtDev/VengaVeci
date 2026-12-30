package com.vengaveci.assistant.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.vengaveci.assistant.Fixtures;
import com.vengaveci.assistant.application.port.out.ModelInput;

class PromptTemplateTests {

	@Test
	void rendersOnlyTheMinimumInputAndHasAStableHash() {
		PromptTemplate prompt = PromptTemplate.load();
		String text = prompt.render(new ModelInput(Fixtures.PRODUCT, new BigDecimal("4.000"), 125, 500, 550, 550, 2,
				new BigDecimal("0.500"), 48));

		assertEquals("rescue-basket.v1", prompt.version());
		assertEquals(64, prompt.hash().length());
		assertEquals(prompt.hash(), PromptTemplate.load().hash());
		assertTrue(text.contains("productId: " + Fixtures.PRODUCT));
		assertTrue(text.contains("minimumPriceCents: 550"));
		assertFalse(text.contains("{{"), "Every placeholder is filled.");
		assertFalse(text.contains(Fixtures.TENANT.toString()), "No tenant id reaches the model.");
	}
}
