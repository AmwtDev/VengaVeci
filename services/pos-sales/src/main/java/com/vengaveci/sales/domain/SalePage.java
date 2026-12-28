package com.vengaveci.sales.domain;

import java.util.List;

/** One page of a tenant's sales, newest first. nextCursor is null on the last page. */
public record SalePage(List<Sale> sales, String nextCursor) {
}
