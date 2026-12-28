package com.vengaveci.sales.application.usecase;

import com.vengaveci.sales.domain.Sale;

/** replayed is true when the Idempotency-Key was already used with the same request. */
public record SaleResult(Sale sale, boolean replayed) {
}
