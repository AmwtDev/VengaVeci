package com.vengaveci.promotions.domain;

/** A state transition or price that the promotion rules do not allow. */
public class PromotionRuleException extends RuntimeException {

	public enum Reason {
		/** The promotion is not in the state the operation needs. */
		INVALID_STATE,
		/** The promotion's validity has ended. */
		EXPIRED,
		/** BR-02: the price is below cost plus the minimum margin and no clearance reason was given. */
		BELOW_MINIMUM_PRICE
	}

	private final Reason reason;

	public PromotionRuleException(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
