package com.vengaveci.catalog.domain;

/** A global product category, shared by every tenant and managed only by Flyway. */
public record Category(String code, String name) {
}
