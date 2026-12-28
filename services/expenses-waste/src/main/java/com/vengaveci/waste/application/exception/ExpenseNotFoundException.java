package com.vengaveci.waste.application.exception;

/** The expense does not exist in the caller's tenant; another tenant's expense looks the same. */
public class ExpenseNotFoundException extends RuntimeException {

	public ExpenseNotFoundException() {
		super("The expense was not found.");
	}
}
