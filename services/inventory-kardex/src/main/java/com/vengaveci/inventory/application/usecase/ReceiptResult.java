package com.vengaveci.inventory.application.usecase;

import com.vengaveci.inventory.domain.StockReceipt;

/** {@code replayed} is true when an earlier request with the same Idempotency-Key is returned again. */
public record ReceiptResult(StockReceipt receipt, boolean replayed) {
}
