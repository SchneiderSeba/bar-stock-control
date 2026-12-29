-- Historical order snapshots are independent of mutable product/supplier records.
CREATE TABLE IF NOT EXISTS purchase_orders (
    id varchar(36) PRIMARY KEY,
    request_hash varchar(64) NOT NULL,
    created_by varchar(180) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    snapshot varchar(1048576) NOT NULL,
    html varchar(1048576) NOT NULL,
    csv varchar(1048576) NOT NULL,
    pdf varchar(2097152) NOT NULL,
    status varchar(16) NOT NULL,
    send_started_at timestamp(6) with time zone,
    sent_at timestamp(6) with time zone,
    sent_by varchar(180)
);
