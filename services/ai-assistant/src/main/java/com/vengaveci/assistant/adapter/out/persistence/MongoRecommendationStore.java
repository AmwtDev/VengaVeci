package com.vengaveci.assistant.adapter.out.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import com.vengaveci.assistant.application.port.out.RecommendationStore;
import com.vengaveci.assistant.domain.Page;
import com.vengaveci.assistant.domain.Proposal;
import com.vengaveci.assistant.domain.Recommendation;
import com.vengaveci.assistant.domain.RecommendationStatus;

import jakarta.annotation.PostConstruct;

/**
 * One document per recommendation in {@code recommendations} (01 Data Model by Service, 3.8). The unique index on
 * the signal makes generation idempotent; every query filters by tenant.
 */
@Repository
class MongoRecommendationStore implements RecommendationStore {

	static final String COLLECTION = "recommendations";
	/** A cursor is the last item's creation time in milliseconds and its id. */
	private static final Pattern CURSOR = Pattern.compile("^([0-9]{1,15})_([0-9a-f-]{36})$");

	private final MongoTemplate mongo;

	MongoRecommendationStore(MongoTemplate mongo) {
		this.mongo = mongo;
	}

	@PostConstruct
	void createIndexes() {
		var indexes = mongo.indexOps(COLLECTION);
		indexes.createIndex(new Index().on("signalEventId", Sort.Direction.ASC).unique().named("ux_signal"));
		indexes.createIndex(new Index().on("tenantId", Sort.Direction.ASC).on("createdAt", Sort.Direction.DESC)
				.on("_id", Sort.Direction.DESC).named("ix_tenant_created"));
		indexes.createIndex(new Index().on("tenantId", Sort.Direction.ASC).on("lotId", Sort.Direction.ASC)
				.on("status", Sort.Direction.ASC).named("ix_tenant_lot_status"));
	}

	@Override
	public Optional<Recommendation> findBySignal(UUID signalEventId) {
		return one(new Query(Criteria.where("signalEventId").is(signalEventId.toString())));
	}

	@Override
	public Recommendation insert(Recommendation recommendation) {
		try {
			mongo.insert(document(recommendation), COLLECTION);
			return recommendation;
		} catch (DuplicateKeyException exception) {
			return findBySignal(recommendation.signalEventId()).orElseThrow(() -> exception);
		}
	}

	@Override
	public void markNotified(UUID id, Instant at) {
		mongo.updateFirst(new Query(Criteria.where("_id").is(id.toString())),
				new Update().set("notifiedAt", Date.from(at)), COLLECTION);
	}

	@Override
	public Optional<Recommendation> find(UUID tenantId, UUID id) {
		return one(new Query(Criteria.where("_id").is(id.toString()).and("tenantId").is(tenantId.toString())));
	}

	@Override
	public Page<Recommendation> list(UUID tenantId, RecommendationStatus status, Instant now, String cursor,
			int limit) {
		List<Criteria> filters = new ArrayList<>(List.of(Criteria.where("tenantId").is(tenantId.toString())));
		if (status == RecommendationStatus.PENDING_REVIEW) {
			filters.add(Criteria.where("status").is(status.name()).and("validUntil").gt(Date.from(now)));
		} else if (status == RecommendationStatus.EXPIRED) {
			filters.add(Criteria.where("status").is(RecommendationStatus.PENDING_REVIEW.name())
					.and("validUntil").lte(Date.from(now)));
		} else if (status != null) {
			filters.add(Criteria.where("status").is(status.name()));
		}
		if (cursor != null) {
			var matcher = CURSOR.matcher(cursor);
			if (!matcher.matches()) {
				throw new IllegalArgumentException("Invalid cursor.");
			}
			Date at = new Date(Long.parseLong(matcher.group(1)));
			String id = matcher.group(2);
			filters.add(new Criteria().orOperator(
					Criteria.where("createdAt").lt(at),
					Criteria.where("createdAt").is(at).and("_id").lt(id)));
		}
		Query query = new Query(new Criteria().andOperator(filters))
				.with(Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "_id")))
				.limit(limit + 1);
		List<Recommendation> rows = mongo.find(query, Document.class, COLLECTION).stream()
				.map(MongoRecommendationStore::recommendation).toList();
		if (rows.size() <= limit) {
			return new Page<>(rows, null);
		}
		List<Recommendation> page = rows.subList(0, limit);
		Recommendation last = page.get(limit - 1);
		return new Page<>(page, last.createdAt().toEpochMilli() + "_" + last.id());
	}

	@Override
	public boolean dismiss(UUID tenantId, UUID id, String actor, Instant now) {
		Query query = new Query(Criteria.where("_id").is(id.toString()).and("tenantId").is(tenantId.toString())
				.and("status").is(RecommendationStatus.PENDING_REVIEW.name()).and("validUntil").gt(Date.from(now)));
		Update update = new Update().set("status", RecommendationStatus.DISMISSED.name())
				.set("decidedAt", Date.from(now)).set("decidedBy", actor);
		return mongo.updateFirst(query, update, COLLECTION).getModifiedCount() == 1;
	}

	@Override
	public long accept(UUID tenantId, UUID lotId, UUID promotionId, long priceCents, Instant at) {
		Query query = new Query(Criteria.where("tenantId").is(tenantId.toString()).and("lotId").is(lotId.toString())
				.and("status").is(RecommendationStatus.PENDING_REVIEW.name()));
		Update update = new Update().set("status", RecommendationStatus.ACCEPTED.name())
				.set("decidedAt", Date.from(at)).set("decidedBy", "promotion-rules")
				.set("acceptedPromotionId", promotionId.toString()).set("acceptedPriceCents", priceCents);
		return mongo.updateMulti(query, update, COLLECTION).getModifiedCount();
	}

	private Optional<Recommendation> one(Query query) {
		return Optional.ofNullable(mongo.findOne(query, Document.class, COLLECTION))
				.map(MongoRecommendationStore::recommendation);
	}

	static Document document(Recommendation r) {
		Proposal p = r.proposal();
		List<Document> items = p.items().stream()
				.map(item -> new Document("productId", item.productId().toString())
						.append("quantity", item.quantity().toPlainString()))
				.toList();
		return new Document("_id", r.id().toString())
				.append("tenantId", r.tenantId().toString())
				.append("signalEventId", r.signalEventId().toString())
				.append("lotId", r.lotId().toString())
				.append("productId", r.productId().toString())
				.append("status", r.status().name())
				.append("source", r.source().name())
				.append("proposal", new Document("title", p.title())
						.append("items", items)
						.append("suggestedPriceCents", p.suggestedPriceCents())
						.append("validHours", p.validHours())
						.append("message", p.message())
						.append("reason", p.reason())
						.append("confidence", p.confidence().toPlainString()))
				.append("costCents", r.costCents())
				.append("minimumPriceCents", r.minimumPriceCents())
				.append("modelId", r.modelId())
				.append("modelVersion", r.modelVersion())
				.append("promptVersion", r.promptVersion())
				.append("promptHash", r.promptHash())
				.append("fallbackReason", r.fallbackReason())
				.append("modelViolations", r.modelViolations())
				.append("createdAt", Date.from(r.createdAt()))
				.append("validUntil", Date.from(r.validUntil()))
				.append("decidedAt", date(r.decidedAt()))
				.append("decidedBy", r.decidedBy())
				.append("acceptedPromotionId", r.acceptedPromotionId() == null ? null : r.acceptedPromotionId().toString())
				.append("acceptedPriceCents", r.acceptedPriceCents())
				.append("notifiedAt", date(r.notifiedAt()));
	}

	static Recommendation recommendation(Document d) {
		Document p = d.get("proposal", Document.class);
		List<Proposal.Item> items = p.getList("items", Document.class).stream()
				.map(item -> new Proposal.Item(UUID.fromString(item.getString("productId")),
						new BigDecimal(item.getString("quantity"))))
				.toList();
		Proposal proposal = new Proposal(p.getString("title"), items, number(p.get("suggestedPriceCents")),
				(int) number(p.get("validHours")), p.getString("message"), p.getString("reason"),
				new BigDecimal(p.getString("confidence")));
		Object price = d.get("acceptedPriceCents");
		return new Recommendation(
				UUID.fromString(d.getString("_id")),
				UUID.fromString(d.getString("tenantId")),
				UUID.fromString(d.getString("signalEventId")),
				UUID.fromString(d.getString("lotId")),
				UUID.fromString(d.getString("productId")),
				RecommendationStatus.valueOf(d.getString("status")),
				Recommendation.Source.valueOf(d.getString("source")),
				proposal,
				number(d.get("costCents")),
				number(d.get("minimumPriceCents")),
				d.getString("modelId"),
				d.getString("modelVersion"),
				d.getString("promptVersion"),
				d.getString("promptHash"),
				d.getString("fallbackReason"),
				d.getList("modelViolations", String.class),
				instant(d.getDate("createdAt")),
				instant(d.getDate("validUntil")),
				instant(d.getDate("decidedAt")),
				d.getString("decidedBy"),
				d.getString("acceptedPromotionId") == null ? null : UUID.fromString(d.getString("acceptedPromotionId")),
				price == null ? null : number(price),
				instant(d.getDate("notifiedAt")));
	}

	private static long number(Object value) {
		return ((Number) value).longValue();
	}

	private static Date date(Instant value) {
		return value == null ? null : Date.from(value);
	}

	private static Instant instant(Date value) {
		return value == null ? null : value.toInstant();
	}
}
