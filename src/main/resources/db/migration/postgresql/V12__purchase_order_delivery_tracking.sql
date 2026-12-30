-- Additive receipt and status data; old SENT rows deliberately have no fabricated receipt.
ALTER TABLE IF EXISTS purchase_orders ADD COLUMN IF NOT EXISTS provider_message_id varchar(36);
ALTER TABLE IF EXISTS purchase_orders ADD COLUMN IF NOT EXISTS delivery_status varchar(16);
ALTER TABLE IF EXISTS purchase_orders ADD COLUMN IF NOT EXISTS delivery_attempted_at timestamp(6) with time zone;
ALTER TABLE IF EXISTS purchase_orders ADD COLUMN IF NOT EXISTS delivery_checked_at timestamp(6) with time zone;
ALTER TABLE IF EXISTS purchase_orders ADD COLUMN IF NOT EXISTS delivery_error_code varchar(40);
ALTER TABLE IF EXISTS purchase_orders ADD COLUMN IF NOT EXISTS delivery_reconciled_at timestamp(6) with time zone;
ALTER TABLE IF EXISTS purchase_orders ADD COLUMN IF NOT EXISTS delivery_reconciled_by varchar(180);
DO $$ BEGIN
 IF to_regclass('purchase_orders') IS NOT NULL THEN
  CREATE UNIQUE INDEX IF NOT EXISTS purchase_orders_provider_message_id_unique ON purchase_orders(provider_message_id);
 END IF;
END $$;
