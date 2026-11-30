ALTER TABLE dbo.ride_session
    ADD fare_unlock_fee decimal(10, 2) NULL,
        fare_hourly_rate decimal(10, 2) NULL,
        fare_distance_rate decimal(14, 4) NULL;
