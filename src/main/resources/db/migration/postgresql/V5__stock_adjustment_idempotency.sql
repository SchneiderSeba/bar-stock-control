-- Historical movements keep null operation identity; no balance or movement is rewritten.
ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS adjustment_request_id varchar(36);
ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS adjustment_actor varchar(180);
CREATE UNIQUE INDEX IF NOT EXISTS uk_stock_adjustment_request ON stock_movements (adjustment_request_id);
