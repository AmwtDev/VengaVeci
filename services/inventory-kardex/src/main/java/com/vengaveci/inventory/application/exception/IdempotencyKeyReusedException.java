package com.vengaveci.inventory.application.exception;

/** The Idempotency-Key was already used by this tenant for a different request. */
public class IdempotencyKeyReusedException extends RuntimeException {
}
