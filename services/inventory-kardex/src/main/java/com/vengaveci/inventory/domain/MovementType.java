package com.vengaveci.inventory.domain;

/** RECEIPT is recorded here; SALE comes from POS Sales (AM-55), WASTE from Expenses and Waste (AM-67). */
public enum MovementType {
	RECEIPT,
	SALE,
	WASTE,
	ADJUSTMENT
}
