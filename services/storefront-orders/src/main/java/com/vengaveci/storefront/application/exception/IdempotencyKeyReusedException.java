package com.vengaveci.storefront.application.exception;

/** The Idempotency-Key was already used by this customer for a different order. */
public class IdempotencyKeyReusedException extends RuntimeException {
}
