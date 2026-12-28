package com.vengaveci.inventory.domain;

/** RECEIPT is recorded here; SALE, WASTE, and ADJUSTMENT arrive with later issues (AM-55 and others). */
public enum MovementType {
	RECEIPT,
	SALE,
	WASTE,
	ADJUSTMENT
}
