-- Global categories and product templates (AM-37). Shared by every tenant, managed only by migrations,
-- and read-only for the service user. Templates carry no price: prices belong to the tenant.
CREATE TABLE category (
    code VARCHAR(40) PRIMARY KEY CHECK (code ~ '^[A-Z][A-Z0-9_]*$'),
    name VARCHAR(80) NOT NULL,
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE product_template (
    id UUID PRIMARY KEY,
    category_code VARCHAR(40) NOT NULL REFERENCES category (code),
    code VARCHAR(60) NOT NULL UNIQUE CHECK (code ~ '^[A-Z][A-Z0-9_]*$'),
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    unit_of_measure VARCHAR(20) NOT NULL
        CHECK (unit_of_measure IN ('UNIT', 'KILOGRAM', 'GRAM', 'LITER', 'MILLILITER', 'PACKAGE')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_product_template_category ON product_template (category_code);

-- Synthetic starter set for neighborhood stores in Quito (no production data in QA).
INSERT INTO category (code, name, sort_order) VALUES
    ('FRUITS_VEGETABLES', 'Frutas y verduras', 10),
    ('GROCERIES', 'Abarrotes', 20),
    ('BAKERY', 'Panadería', 30),
    ('DAIRY', 'Lácteos', 40),
    ('BEVERAGES', 'Bebidas', 50),
    ('HARDWARE', 'Ferretería', 60);

INSERT INTO product_template (id, category_code, code, name, description, unit_of_measure) VALUES
    ('0cd06220-85a7-584e-bce6-7b5d41d94cc4', 'FRUITS_VEGETABLES', 'BANANA', 'Guineo', 'Guineo maduro, por kilo', 'KILOGRAM'),
    ('c486cd5d-a72c-551f-a3b5-daa3e80d87ea', 'FRUITS_VEGETABLES', 'TOMATO', 'Tomate riñón', 'Tomate riñón, por kilo', 'KILOGRAM'),
    ('12cfa126-6057-516e-af14-f31226a632ad', 'FRUITS_VEGETABLES', 'ONION', 'Cebolla paiteña', 'Cebolla paiteña, por kilo', 'KILOGRAM'),
    ('c28a4ce7-4801-551e-8f1a-7f3dce6e89c9', 'FRUITS_VEGETABLES', 'AVOCADO', 'Aguacate', 'Aguacate, por unidad', 'UNIT'),
    ('b68c2d56-be27-569d-8200-79bffdc21124', 'GROCERIES', 'RICE', 'Arroz', 'Arroz blanco, funda de 1 kg', 'PACKAGE'),
    ('b1d20b6e-3101-573f-b0ef-688270da7f04', 'GROCERIES', 'SUGAR', 'Azúcar', 'Azúcar blanca, funda de 1 kg', 'PACKAGE'),
    ('f0b0ea6c-e03b-57ea-b7c5-f9feff3d8bd2', 'GROCERIES', 'SUNFLOWER_OIL', 'Aceite de girasol', 'Aceite de girasol, botella de 1 litro', 'UNIT'),
    ('dce290cf-3e82-5718-84c5-69888bf334cf', 'GROCERIES', 'LENTILS', 'Lenteja', 'Lenteja, funda de 500 g', 'PACKAGE'),
    ('91d10f17-e916-5c9e-9a6e-22315dcf1574', 'BAKERY', 'BREAD_ROLL', 'Pan enrollado', 'Pan enrollado, por unidad', 'UNIT'),
    ('62367349-d795-5cde-9926-e131d0df2522', 'BAKERY', 'SWEET_BREAD', 'Pan de dulce', 'Pan de dulce, por unidad', 'UNIT'),
    ('95a8039a-80cf-5300-8f1f-0239bffb74c2', 'BAKERY', 'CAKE_SLICE', 'Porción de torta', 'Porción de torta del día', 'UNIT'),
    ('742c4a17-f8b3-5ac5-b6eb-2c85d0231e69', 'DAIRY', 'MILK', 'Leche entera', 'Leche entera, funda de 1 litro', 'UNIT'),
    ('b6e88753-dc82-5163-8baf-7c4134271448', 'DAIRY', 'FRESH_CHEESE', 'Queso fresco', 'Queso fresco, unidad de 500 g', 'UNIT'),
    ('c939bd79-a251-5a9e-a6c6-afd4aa6ed63b', 'DAIRY', 'YOGURT', 'Yogur', 'Yogur, botella de 1 litro', 'UNIT'),
    ('e4957568-cfe1-5a27-8b0c-456969d70ccb', 'BEVERAGES', 'BOTTLED_WATER', 'Agua sin gas', 'Agua sin gas, botella de 500 ml', 'UNIT'),
    ('716eaadc-f0d3-5224-9614-0b4b24152fd7', 'BEVERAGES', 'COLA', 'Gaseosa de cola', 'Gaseosa de cola, botella de 1 litro', 'UNIT'),
    ('9def1611-8ec3-5de3-9041-5287071a0515', 'HARDWARE', 'NAILS', 'Clavos de 2 pulgadas', 'Clavos de acero de 2 pulgadas, por kilo', 'KILOGRAM'),
    ('88c731b6-0b45-5932-a7fe-c8ebe4f20279', 'HARDWARE', 'PVC_TAPE', 'Cinta aislante', 'Cinta aislante de PVC, rollo', 'UNIT'),
    ('606bfad7-4f87-5740-97fe-05535d3fb2e7', 'HARDWARE', 'PAINTBRUSH', 'Brocha de 2 pulgadas', 'Brocha de 2 pulgadas', 'UNIT');
