package com.vengaveci.assistant.application.usecase;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import com.vengaveci.assistant.application.port.out.ModelInput;

/**
 * The prompt template versioned in the repository (S6-02). Every recommendation records its version and SHA-256,
 * so an audit can tell which exact text a provider received.
 */
public final class PromptTemplate {

	public static final String VERSION = "rescue-basket.v1";
	private static final String RESOURCE = "/prompts/" + VERSION + ".md";

	private final String text;
	private final String hash;

	private PromptTemplate(String text) {
		this.text = text;
		this.hash = sha256(text);
	}

	public static PromptTemplate load() {
		try (InputStream input = PromptTemplate.class.getResourceAsStream(RESOURCE)) {
			if (input == null) {
				throw new IllegalStateException("The prompt template " + RESOURCE + " is missing.");
			}
			return new PromptTemplate(new String(input.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException exception) {
			throw new IllegalStateException("The prompt template cannot be read.", exception);
		}
	}

	public String version() {
		return VERSION;
	}

	public String hash() {
		return hash;
	}

	/** The prompt for one input; only the fields of {@link ModelInput} reach the provider. */
	public String render(ModelInput input) {
		return text
				.replace("{{productId}}", input.productId().toString())
				.replace("{{quantityAtRisk}}", input.quantityAtRisk().toPlainString())
				.replace("{{unitCostCents}}", Long.toString(input.unitCostCents()))
				.replace("{{costCents}}", Long.toString(input.costCents()))
				.replace("{{minimumPriceCents}}", Long.toString(input.minimumPriceCents()))
				.replace("{{suggestedPriceCents}}", Long.toString(input.suggestedPriceCents()))
				.replace("{{daysToExpiry}}", Integer.toString(input.daysToExpiry()))
				.replace("{{averageDailySales}}", input.averageDailySales().toPlainString())
				.replace("{{maxValidHours}}", Integer.toString(input.maxValidHours()));
	}

	private static String sha256(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available.", exception);
		}
	}
}
