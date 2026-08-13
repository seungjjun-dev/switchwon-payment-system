insert into customer (id, created_at) values
    (1, timestamp with time zone '2026-08-13 10:00:00+09:00'),
    (2, timestamp with time zone '2026-08-13 10:00:00+09:00');

insert into wallet (id, customer_id, balance, updated_at) values
    (1, 1, 50000, timestamp with time zone '2026-08-13 10:00:00+09:00'),
    (2, 2, 0, timestamp with time zone '2026-08-13 10:00:00+09:00');
