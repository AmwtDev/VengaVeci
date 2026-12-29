package com.vengaveci.promotions.domain;

/**
 * Lifecycle of a rescue promotion (05 Dynamic Flows, Flow B). Nothing reaches PUBLISHED without the owner's
 * approval first (BR-03). EXPIRED is derived: a PROPOSED or APPROVED promotion whose validity has ended.
 */
public enum PromotionStatus {
	PROPOSED,
	APPROVED,
	PUBLISHED,
	REJECTED,
	EXPIRED
}
