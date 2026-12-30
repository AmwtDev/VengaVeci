package com.vengaveci.assistant.adapter.in.web;

/** The response records of {@link RecommendationsController}, for the contract test against the OpenAPI file. */
public final class AssistantContractTypes {

	public static final Class<?> LIST = RecommendationsController.RecommendationListResponse.class;
	public static final Class<?> RECOMMENDATION = RecommendationsController.RecommendationResponse.class;
	public static final Class<?> ITEM = RecommendationsController.RecommendationItemResponse.class;

	private AssistantContractTypes() {
	}
}
