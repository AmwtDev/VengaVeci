package com.vengaveci.storefront.application.usecase;

/** A recorded value and whether it is the replay of an earlier request with the same idempotency key. */
public record Recorded<T>(T value, boolean replayed) {
}
