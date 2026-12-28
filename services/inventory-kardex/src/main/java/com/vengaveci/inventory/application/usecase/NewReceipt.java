package com.vengaveci.inventory.application.usecase;

import java.time.Instant;
import java.util.List;

import com.vengaveci.inventory.domain.ReceiptLine;

/** An owner's stock receipt. {@code receivedAt} defaults to now. */
public record NewReceipt(String supplierReference, Instant receivedAt, List<ReceiptLine> lines) {

	public NewReceipt {
		lines = List.copyOf(lines);
	}
}
