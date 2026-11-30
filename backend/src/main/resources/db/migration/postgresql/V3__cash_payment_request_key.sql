ALTER TABLE payment ADD COLUMN cash_request_key varchar(100);

CREATE UNIQUE INDEX ux_payment_ride_cash_key
    ON payment (ride_session_id, cash_request_key)
    WHERE ride_session_id IS NOT NULL AND cash_request_key IS NOT NULL;

CREATE UNIQUE INDEX ux_payment_booking_cash_key
    ON payment (booking_id, cash_request_key)
    WHERE booking_id IS NOT NULL AND cash_request_key IS NOT NULL;
