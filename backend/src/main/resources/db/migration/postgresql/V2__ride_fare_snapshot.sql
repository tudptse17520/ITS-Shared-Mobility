ALTER TABLE ride_session
    ADD COLUMN fare_unlock_fee numeric(10, 2),
    ADD COLUMN fare_hourly_rate numeric(10, 2),
    ADD COLUMN fare_distance_rate numeric(14, 4);
