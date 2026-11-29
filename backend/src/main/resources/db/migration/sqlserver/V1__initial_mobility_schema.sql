-- Baseline from the Hibernate ITS-Shared-Mobility entity mappings.

create table booking (
    created_at datetime2(6),
    expired_at datetime2(6),
    id bigint identity not null,
    planned_end_at datetime2(6) not null,
    planned_start_at datetime2(6) not null,
    station_dock_id bigint,
    user_id bigint not null,
    vehicle_id bigint not null,
    status nvarchar(255) not null check (status in ('PENDING','CONFIRMED','USED','CANCELLED','EXPIRED')),
    primary key (id)
);

create table feedback (
    id bigint identity not null,
    ride_session_id bigint not null,
    description nvarchar(500),
    issue_type nvarchar(255) not null check (issue_type in ('OTHER','WRONG_PLATE','RIDE_OVERTIME','WRONG_RETURN_LOCATION','UNPAID_RIDE')),
    status nvarchar(255) not null check (status in ('REPORTED','PROCESSING','RESOLVED')),
    primary key (id)
);

create table payment (
    amount numeric(10,2) not null,
    booking_id bigint,
    id bigint identity not null,
    payment_time datetime2(6) not null,
    ride_session_id bigint,
    fee_type nvarchar(50) not null check (fee_type in ('RIDE_FEE','BOOKING_DEPOSIT','HISTORICAL_ADJUSTMENT')),
    payment_method nvarchar(50) not null check (payment_method in ('Cash','Momo','Vnpay','Credit_Card')),
    status nvarchar(255) not null check (status in ('PENDING','SUCCESS','FAILED')),
    primary key (id)
);

create table pricing_policy (
    base_price numeric(10,2) not null,
    extra_fee_per_hour numeric(10,2) not null,
    effective_date datetime2(6) not null,
    id bigint identity not null,
    vehicle_type_id bigint,
    status nvarchar(50) not null check (status in ('ACTIVE','INACTIVE')),
    primary key (id)
);

create table ride_session (
    distance_km float(53),
    end_battery_level int,
    end_latitude float(53),
    end_longitude float(53),
    start_battery_level int,
    start_latitude float(53),
    start_longitude float(53),
    total_fee numeric(10,2),
    booking_id bigint,
    ended_at datetime2(6),
    id bigint identity not null,
    started_at datetime2(6) not null,
    station_dock_id bigint,
    user_id bigint,
    vehicle_id bigint,
    plate nvarchar(20) not null,
    session_code nvarchar(50) not null,
    status nvarchar(255) not null check (status in ('IN_PROGRESS','COMPLETED')),
    primary key (id)
);

create table station (
    latitude float(53),
    longitude float(53),
    number_of_zones int not null,
    total_docks int,
    id bigint identity not null,
    station_name nvarchar(100) not null,
    address nvarchar(255) not null,
    status nvarchar(255) not null check (status in ('ACTIVE','MAINTENANCE','INACTIVE')),
    primary key (id)
);

create table station_dock (
    id bigint identity not null,
    station_zone_id bigint,
    dock_name nvarchar(100) not null,
    status nvarchar(255) not null check (status in ('AVAILABLE','OCCUPIED','RESERVED','MAINTENANCE','LOCKED')),
    primary key (id)
);

create table station_zone (
    capacity int not null,
    zone_level int not null,
    id bigint identity not null,
    station_id bigint,
    vehicle_type_id bigint,
    zone_name nvarchar(100) not null,
    status nvarchar(255) not null check (status in ('ACTIVE','MAINTENANCE','LOCKED')),
    primary key (id)
);

create table system_config (
    id int identity not null,
    config_key nvarchar(100) not null,
    config_value nvarchar(500) not null,
    description nvarchar(500),
    primary key (id)
);

create table users (
    id bigint identity not null,
    phone_number nvarchar(20) not null,
    username nvarchar(50) not null,
    full_name nvarchar(100) not null,
    password nvarchar(255) not null,
    role nvarchar(255) not null check (role in ('ADMIN','USER')),
    status nvarchar(255) not null check (status in ('ACTIVE','INACTIVE')),
    primary key (id)
);

create table vehicle (
    battery_level int,
    latitude float(53),
    longitude float(53),
    current_station_id bigint,
    id bigint identity not null,
    user_id bigint,
    vehicle_type_id bigint,
    version bigint,
    lock_status nvarchar(20),
    plate nvarchar(20) not null,
    color nvarchar(30) not null,
    fleet_status nvarchar(30),
    vehicle_code nvarchar(30),
    brand nvarchar(50) not null,
    primary key (id)
);

create table vehicle_telemetry_log (
    battery_level int not null,
    latitude float(53) not null,
    longitude float(53) not null,
    speed_kmh float(53),
    id bigint identity not null,
    recorded_at datetime2(6) not null,
    ride_session_id bigint,
    vehicle_id bigint not null,
    lock_status nvarchar(20) not null,
    primary key (id)
);

create table vehicle_type (
    id bigint identity not null,
    type_name nvarchar(100) not null,
    description nvarchar(255),
    status nvarchar(255) not null check (status in ('ACTIVE','INACTIVE')),
    primary key (id)
);

create unique nonclustered index UK2gbw47sm025jqcdmip15nxhf3
   on ride_session (booking_id) where booking_id is not null;

alter table ride_session
   add constraint UK6h8h7wblxcw6j2uv7h99qiwxi unique (session_code);

alter table system_config
   add constraint UKnpsxm1erd0lbetjn5d3ayrsof unique (config_key);

alter table users
   add constraint UK9q63snka3mdh91as4io72espi unique (phone_number);

alter table users
   add constraint UKr43af9ap4edm43mmtq01oddj6 unique (username);

alter table vehicle
   add constraint UKdptrc1lh70j3qrg5v38fmmw7g unique (plate);

create unique nonclustered index UKtfcrhfwx0tbym1d78rrlymijk
   on vehicle (vehicle_code) where vehicle_code is not null;

alter table vehicle_type
   add constraint UKa8pgku4jv449eiuvqi8j4me4p unique (type_name);

alter table booking
   add constraint FKq19igkf5j8ma4o4so57xrv2tm
   foreign key (station_dock_id)
   references station_dock;

alter table booking
   add constraint FK7udbel7q86k041591kj6lfmvw
   foreign key (user_id)
   references users;

alter table booking
   add constraint FKejehywt60rdh29uvn8ejths82
   foreign key (vehicle_id)
   references vehicle;

alter table feedback
   add constraint FK46wty7r7qbug2otwaik07v4bv
   foreign key (ride_session_id)
   references ride_session;

alter table payment
   add constraint FKqewrl4xrv9eiad6eab3aoja65
   foreign key (booking_id)
   references booking;

alter table payment
   add constraint FKcne9u9nwqr531vuec22atsd8m
   foreign key (ride_session_id)
   references ride_session;

alter table pricing_policy
   add constraint FKb79jgf0y6tk2q1edjeb7qw0rd
   foreign key (vehicle_type_id)
   references vehicle_type;

alter table ride_session
   add constraint FKipq39w2nts274l03c8859gjit
   foreign key (booking_id)
   references booking;

alter table ride_session
   add constraint FKjcl8mnh7rr94qgy5nb3x995hu
   foreign key (station_dock_id)
   references station_dock;

alter table ride_session
   add constraint FK6br71mk9xfj8jfyd7364k4mfn
   foreign key (user_id)
   references users;

alter table ride_session
   add constraint FKhu9gvs4i775kvl3v52xmxefgl
   foreign key (vehicle_id)
   references vehicle;

alter table station_dock
   add constraint FK5tvf4ocwqwjo4mtfurotaq4rl
   foreign key (station_zone_id)
   references station_zone;

alter table station_zone
   add constraint FK6bdclo7g57hy9x0bkesxxwjtx
   foreign key (station_id)
   references station;

alter table station_zone
   add constraint FKpwiv2cr73ql0iphok4h92ojwl
   foreign key (vehicle_type_id)
   references vehicle_type;

alter table vehicle
   add constraint FKjsyud5fw7acrwvuoi3eoien3a
   foreign key (user_id)
   references users;

alter table vehicle
   add constraint FKddtxlc05rojc56bprvek17hnk
   foreign key (vehicle_type_id)
   references vehicle_type;

alter table vehicle_telemetry_log
   add constraint FKbiacsr6j0prrh641n149ma15s
   foreign key (ride_session_id)
   references ride_session;

alter table vehicle_telemetry_log
   add constraint FK3ng87rpn937ucm3pi6muxppjq
   foreign key (vehicle_id)
   references vehicle;
