package com.vengaveci.catalog.adapter.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.catalog.application.port.out.CatalogReferenceRepository;
import com.vengaveci.catalog.domain.Category;
import com.vengaveci.catalog.domain.ProductTemplate;
import com.vengaveci.catalog.domain.UnitOfMeasure;

@Repository
public class CatalogReferencePersistenceAdapter implements CatalogReferenceRepository {

	private static final String TEMPLATE_COLUMNS =
			"id, category_code, code, name, description, unit_of_measure";

	private final JdbcTemplate jdbcTemplate;

	public CatalogReferencePersistenceAdapter(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Override
	public List<Category> findCategories() {
		return jdbcTemplate.query(
				"SELECT code, name FROM category ORDER BY sort_order, code",
				(row, index) -> new Category(row.getString("code"), row.getString("name")));
	}

	@Override
	public boolean categoryExists(String categoryCode) {
		Integer count = jdbcTemplate.queryForObject(
				"SELECT count(*) FROM category WHERE code = ?", Integer.class, categoryCode);
		return count != null && count > 0;
	}

	@Override
	public List<ProductTemplate> findTemplates(String categoryCode) {
		if (categoryCode == null) {
			return jdbcTemplate.query(
					"SELECT " + TEMPLATE_COLUMNS + " FROM product_template ORDER BY category_code, name",
					CatalogReferencePersistenceAdapter::template);
		}
		return jdbcTemplate.query(
				"SELECT " + TEMPLATE_COLUMNS + " FROM product_template WHERE category_code = ? ORDER BY name",
				CatalogReferencePersistenceAdapter::template,
				categoryCode);
	}

	@Override
	public Optional<ProductTemplate> findTemplate(UUID templateId) {
		return jdbcTemplate.query(
				"SELECT " + TEMPLATE_COLUMNS + " FROM product_template WHERE id = ?",
				CatalogReferencePersistenceAdapter::template,
				templateId).stream().findFirst();
	}

	private static ProductTemplate template(ResultSet row, int index) throws SQLException {
		return new ProductTemplate(
				row.getObject("id", UUID.class),
				row.getString("category_code"),
				row.getString("code"),
				row.getString("name"),
				row.getString("description"),
				UnitOfMeasure.valueOf(row.getString("unit_of_measure")));
	}
}
