package com.vengaveci.storefront.domain;

import java.util.List;

/** An order request or transition that the order rules do not allow. */
public class OrderRuleException extends RuntimeException {

	public enum Reason {
		/** BR-04: the promotions belong to more than one store. */
		MULTIPLE_STORES,
		/** A promotion is not published, not valid now, or taken by another order. */
		PROMOTION_UNAVAILABLE,
		/** The order's pickup window has ended. */
		ORDER_EXPIRED,
		/** The order cannot move from its status to the requested one. */
		INVALID_TRANSITION
	}

	private final Reason reason;
	private final List<String> fields;

	public OrderRuleException(Reason reason, List<String> fields) {
		super(reason.name());
		this.reason = reason;
		this.fields = List.copyOf(fields);
	}

	public Reason reason() {
		return reason;
	}

	public List<String> fields() {
		return fields;
	}
}
