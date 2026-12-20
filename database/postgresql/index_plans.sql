-- Run only on a restored, disposable copy. EXPLAIN ANALYZE executes these read-only queries.
-- Replace the product and date window with representative fixture values.
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM stock_movements WHERE product_id=5 ORDER BY created_at DESC,id DESC LIMIT 50;
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM shift_entries WHERE shift_date BETWEEN current_date-10 AND current_date ORDER BY shift_date,employee_id;
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM supplier_invoices ORDER BY invoice_date DESC,id DESC LIMIT 25;
EXPLAIN (ANALYZE, BUFFERS) SELECT id,lines_json FROM sales_reports WHERE status='APPLIED' AND start_date <= current_date AND end_date >= current_date-30;
