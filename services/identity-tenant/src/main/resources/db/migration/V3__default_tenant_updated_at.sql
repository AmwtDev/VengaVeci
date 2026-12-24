DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'tenant'
          AND column_name = 'updated_at'
    ) THEN
        ALTER TABLE tenant ALTER COLUMN updated_at SET DEFAULT now();
    END IF;
END $$;
