package com.vengaveci.assistant.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.Fixtures;
import com.vengaveci.assistant.application.exception.InvalidProposalException;
import com.vengaveci.assistant.domain.Proposal;

class ProposalParserTests {

	private static final String VALID = """
			{"title":"Canasta","items":[{"productId":"%s","quantity":"2.5"}],"suggestedPriceCents":550,
			 "validHours":12,"message":"Retira hoy.","reason":"Vence pronto.","confidence":0.78}
			""".formatted(Fixtures.PRODUCT);

	private final ProposalParser parser = new ProposalParser(new ObjectMapper());

	@Test
	void readsAProposalThatMatchesTheSchema() {
		Proposal proposal = parser.parse(VALID);
		assertEquals("Canasta", proposal.title());
		assertEquals(new BigDecimal("2.5"), proposal.items().get(0).quantity());
		assertEquals(550, proposal.suggestedPriceCents());
		assertEquals(12, proposal.validHours());
		assertEquals(new BigDecimal("0.78"), proposal.confidence());
	}

	@Test
	void rejectsAnythingOutsideTheSchema() {
		for (String invalid : new String[] {
				"Here is your basket: {}",
				"[]",
				VALID.replace("\"confidence\":0.78", "\"confidence\":0.78,\"url\":\"x\""),
				VALID.replace(",\"confidence\":0.78", ""),
				VALID.replace("\"suggestedPriceCents\":550", "\"suggestedPriceCents\":\"550\""),
				VALID.replace("\"suggestedPriceCents\":550", "\"suggestedPriceCents\":5.5"),
				VALID.replace("\"quantity\":\"2.5\"", "\"quantity\":2.5"),
				VALID.replace("\"quantity\":\"2.5\"", "\"quantity\":\"2.5555\""),
				VALID.replace("\"productId\":\"" + Fixtures.PRODUCT + "\"", "\"productId\":\"rice\""),
				VALID.replace("\"quantity\":\"2.5\"}", "\"quantity\":\"2.5\",\"note\":\"x\"}"),
				VALID.replace("\"items\":[{", "\"items\":[]").replaceAll("\"productId\".*?\\}\\]", ""),
				VALID.replace("\"confidence\":0.78", "\"confidence\":\"high\"")}) {
			assertThrows(InvalidProposalException.class, () -> parser.parse(invalid), invalid);
		}
	}
}
