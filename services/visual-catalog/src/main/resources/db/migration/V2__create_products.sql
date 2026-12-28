-- Tenant products (AM-38). Every query filters by tenant_id. Money is integer cents.
CREATE TABLE product (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    template_id UUID REFERENCES product_template (id),
    category_code VARCHAR(40) NOT NULL REFERENCES category (code),
    name VARCHAR(120) NOT NULL CHECK (length(btrim(name)) > 0),
    description VARCHAR(500),
    unit_of_measure VARCHAR(20) NOT NULL
        CHECK (unit_of_measure IN ('UNIT', 'KILOGRAM', 'GRAM', 'LITER', 'MILLILITER', 'PACKAGE')),
    price_cents BIGINT NOT NULL CHECK (price_cents BETWEEN 0 AND 100000000),
    status VARCHAR(20) NOT NULL CHECK (status IN ('DRAFT', 'PUBLISHED')),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CHECK (status <> 'PUBLISHED' OR price_cents > 0)
);

CREATE INDEX ix_product_tenant ON product (tenant_id, name);
CREATE UNIQUE INDEX ux_product_tenant_name ON product (tenant_id, lower(name));
CREATE UNIQUE INDEX ux_product_tenant_template ON product (tenant_id, template_id)
    WHERE template_id IS NOT NULL;
