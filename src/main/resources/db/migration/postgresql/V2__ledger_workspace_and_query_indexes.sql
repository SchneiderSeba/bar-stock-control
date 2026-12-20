-- Deliberately additive: old balances and movement units are not inferred.
ALTER TABLE products ADD COLUMN IF NOT EXISTS stock_opening_quantity numeric(18,6);
ALTER TABLE products ADD COLUMN IF NOT EXISTS stock_opening_unit varchar(255);
ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS quantity_unit varchar(255);

CREATE TABLE IF NOT EXISTS tip_period_creation_lock (id integer PRIMARY KEY);

-- Access paths for the movement feed, calendar, invoice pages and overlap window queries.
CREATE INDEX IF NOT EXISTS ix_stock_movements_product_time ON stock_movements (product_id, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS ix_shift_entries_date_employee ON shift_entries (shift_date, employee_id);
CREATE INDEX IF NOT EXISTS ix_supplier_invoices_date_id ON supplier_invoices (invoice_date DESC, id DESC);
CREATE INDEX IF NOT EXISTS ix_sales_reports_status_end_start ON sales_reports (status, end_date, start_date);
