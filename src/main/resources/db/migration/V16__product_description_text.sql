-- Shopify product descriptions are HTML and routinely exceed 10 000 characters
-- (a real shop's first full sync failed on it). Store them unbounded.
ALTER TABLE products ALTER COLUMN description TYPE text;
