package com.vengaveci.assistant.application.port.out;

/**
 * A model that turns the minimum input into a structured proposal, as raw JSON text (S6-02). Adapters for an LLM
 * or VLM provider plug in here; the rule-based model is always available. The answer is never trusted: it is parsed
 * strictly and checked by guardrails.
 */
public interface RecommendationModel {

	String id();

	String version();

	String propose(ModelInput input);
}
