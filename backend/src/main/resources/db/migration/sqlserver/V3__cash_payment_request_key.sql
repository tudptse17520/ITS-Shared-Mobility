ALTER TABLE dbo.payment ADD cash_request_key nvarchar(100) NULL;
GO

CREATE UNIQUE INDEX ux_payment_ride_cash_key
    ON dbo.payment (ride_session_id, cash_request_key)
    WHERE ride_session_id IS NOT NULL AND cash_request_key IS NOT NULL;

CREATE UNIQUE INDEX ux_payment_booking_cash_key
    ON dbo.payment (booking_id, cash_request_key)
    WHERE booking_id IS NOT NULL AND cash_request_key IS NOT NULL;
