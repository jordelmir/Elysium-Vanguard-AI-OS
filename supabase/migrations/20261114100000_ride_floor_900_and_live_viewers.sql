-- Rides fare floor v4 and live request-viewer leases.
-- CRC minimum is ₡900 for both fare modes. Metered fares retain ₡300/km + ₡60/min.
-- USD OPEN_BID uses the existing ₡500/USD reference, so its floor is 180 cents.
-- Live-viewer counts are lease-backed, distinct drivers; no driver identity/location is exposed.
begin;

alter table public.mobility_pricing_policies
    add column if not exists metered_minimum_fare_minor bigint not null default 0;

update public.mobility_pricing_policies
   set active = false,
       valid_until = coalesce(valid_until, clock_timestamp())
 where market_id = 'CR_GAM'
   and service_category_id = 'STD_RIDE'
   and active = true;

insert into public.mobility_pricing_policies (
    market_id, service_category_id, version, currency_code,
    base_fare_minor, per_meter_numerator, per_meter_denominator,
    per_second_numerator, per_second_denominator,
    minimum_fare_minor, booking_fee_minor, cancellation_fee_minor,
    tax_basis_points, surge_max_basis_points, active,
    metered_minimum_fare_minor, valid_from, valid_until
) values (
    'CR_GAM', 'STD_RIDE', 4, 'CRC',
    0, 300, 1000, 60, 60,
    900, 0, 0, 0, 10000, true,
    900, clock_timestamp(), null
)
on conflict (market_id, service_category_id, version) do update set
    currency_code = excluded.currency_code,
    base_fare_minor = excluded.base_fare_minor,
    per_meter_numerator = excluded.per_meter_numerator,
    per_meter_denominator = excluded.per_meter_denominator,
    per_second_numerator = excluded.per_second_numerator,
    per_second_denominator = excluded.per_second_denominator,
    minimum_fare_minor = excluded.minimum_fare_minor,
    booking_fee_minor = excluded.booking_fee_minor,
    cancellation_fee_minor = excluded.cancellation_fee_minor,
    tax_basis_points = excluded.tax_basis_points,
    surge_max_basis_points = excluded.surge_max_basis_points,
    metered_minimum_fare_minor = excluded.metered_minimum_fare_minor,
    valid_from = excluded.valid_from,
    valid_until = null,
    active = true;

-- RIDE_FARE_RATE_CARD=CR_GAM|STD_RIDE|4|CRC|0|300|60|900|900

create or replace function public.ride_create_request_v4(
    p_request_id uuid,
    p_display_name text,
    p_country_code text,
    p_pickup_latitude double precision,
    p_pickup_longitude double precision,
    p_pickup_address text,
    p_destination_latitude double precision,
    p_destination_longitude double precision,
    p_destination_address text,
    p_offered_fare_minor bigint,
    p_currency text,
    p_payment_method text,
    p_stops jsonb,
    p_fare_mode text,
    p_distance_rate_minor_per_km bigint,
    p_time_rate_minor_per_minute bigint,
    p_estimated_distance_meters bigint,
    p_estimated_duration_seconds bigint,
    p_fare_rate_card_version bigint,
    p_allows_in_trip_stops boolean,
    p_idempotency_key text,
    p_preferences jsonb default '{}'::jsonb,
    p_market_id text default 'CR_GAM',
    p_service_category_id text default 'STD_RIDE'
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_user_id uuid := (select auth.uid());
    v_request_hash text;
    v_replay jsonb;
    v_base jsonb;
    v_response jsonb;
    v_expected_fare bigint;
    v_policy public.mobility_pricing_policies%rowtype;
    v_expected_dist_rate bigint;
    v_expected_time_rate bigint;
    v_base_fare bigint;
    v_dist_fare bigint;
    v_time_fare bigint;
    v_raw_fare bigint;
    v_effective_rate_card_version bigint;
    v_open_bid_minimum bigint;
    v_child_key text := 'v2:' || public.ride_command_hash(to_jsonb(p_idempotency_key));
begin
    if v_user_id is null then
        return public.ride_command_error('UNAUTHENTICATED', 'Autenticación requerida', false);
    end if;

    if coalesce(p_fare_mode, '') not in ('OPEN_BID', 'METERED_TIME_DISTANCE') or
       coalesce(p_estimated_distance_meters, -1) < 0 or
       coalesce(p_estimated_duration_seconds, -1) < 0 or
       coalesce(p_fare_rate_card_version, 0) <= 0
    then
        return public.ride_command_error('VALIDATION_ERROR', 'Contrato tarifario inválido', false);
    end if;

    -- Legacy versions remain valid wire contracts for installed Android APKs.
    -- They resolve to the current CR_GAM standard card; new rows record v4.
    v_effective_rate_card_version := case
        when coalesce(p_market_id, 'CR_GAM') = 'CR_GAM'
         and coalesce(p_service_category_id, 'STD_RIDE') = 'STD_RIDE'
         and p_fare_rate_card_version in (2, 3, 4) then 4
        when coalesce(p_market_id, 'CR_GAM') = 'CR_GAM'
         and coalesce(p_service_category_id, 'STD_RIDE') = 'STD_RIDE'
         and p_fare_rate_card_version = 1
         and p_fare_mode = 'OPEN_BID' then 4
        else p_fare_rate_card_version
    end;

    -- Lookup authoritative pricing policy for market, category, and rate card version
    select * into v_policy
    from public.mobility_pricing_policies
    where market_id = coalesce(p_market_id, 'CR_GAM')
      and service_category_id = coalesce(p_service_category_id, 'STD_RIDE')
      and active = true
      and (valid_until is null or valid_until > clock_timestamp())
      and version = v_effective_rate_card_version
    order by version desc
    limit 1;

    if not found then
        return public.ride_command_error('POLICY_NOT_FOUND', 'Política tarifaria no configurada para el mercado', false);
    end if;

    -- Compute expected rates from authoritative policy
    v_expected_dist_rate := (v_policy.per_meter_numerator * 1000) / v_policy.per_meter_denominator;
    v_expected_time_rate := (v_policy.per_second_numerator * 60) / v_policy.per_second_denominator;
    v_base_fare := v_policy.base_fare_minor + v_policy.booking_fee_minor;

    if p_fare_mode = 'OPEN_BID' then
        if coalesce(p_distance_rate_minor_per_km, -1) <> 0 or
           coalesce(p_time_rate_minor_per_minute, -1) <> 0 or
           coalesce(p_allows_in_trip_stops, true)
        then
            return public.ride_command_error(
                'FARE_POLICY_VIOLATION',
                'Pon tu precio solo admite paradas declaradas antes de publicar',
                false
            );
        end if;
        if upper(coalesce(p_currency, '')) = v_policy.currency_code then
            v_open_bid_minimum := v_policy.minimum_fare_minor;
        elsif upper(coalesce(p_currency, '')) = 'USD' and v_policy.currency_code = 'CRC' then
            -- Keep USD aligned to the existing Costa Rica fare form reference: ₡500/USD.
            v_open_bid_minimum := ceil((v_policy.minimum_fare_minor::numeric * 100) / 500)::bigint;
        else
            return public.ride_command_error(
                'FARE_CURRENCY_UNSUPPORTED',
                'La moneda no tiene un mínimo de tarifa configurado para este mercado',
                false
            );
        end if;
        if p_offered_fare_minor < v_open_bid_minimum then
            return public.ride_command_error(
                'FARE_BELOW_MINIMUM',
                'La oferta no puede ser inferior al mínimo de ' || v_open_bid_minimum || ' ' || upper(p_currency),
                false
            );
        end if;
        v_expected_fare := p_offered_fare_minor;
    else
        -- Metered time-distance mode: rates must match authoritative policy
        if p_currency <> v_policy.currency_code or
           p_distance_rate_minor_per_km <> v_expected_dist_rate or
           p_time_rate_minor_per_minute <> v_expected_time_rate or
           not coalesce(p_allows_in_trip_stops, false)
        then
            return public.ride_command_error(
                'FARE_POLICY_VIOLATION',
                'Tarifa medida requiere ' || v_expected_dist_rate || ' ' || v_policy.currency_code || '/km y ' || v_expected_time_rate || ' ' || v_policy.currency_code || '/min',
                false
            );
        end if;

        v_dist_fare := ceil((p_estimated_distance_meters::numeric * v_policy.per_meter_numerator) / v_policy.per_meter_denominator)::bigint;
        v_time_fare := ceil((p_estimated_duration_seconds::numeric * v_policy.per_second_numerator) / v_policy.per_second_denominator)::bigint;
        v_raw_fare := v_base_fare + v_dist_fare + v_time_fare;
        v_expected_fare := greatest(v_raw_fare, v_policy.metered_minimum_fare_minor);

        -- Older APKs used the former ₡1,000 metered minimum (rate-card v2/v3).
        -- Accept their exact legacy quote, including ₡1,000 for zero/tiny trips,
        -- while persisting the current authoritative v4 amount. A transitional
        -- client may also send the raw from-zero total before applying any floor.
        if p_offered_fare_minor <> v_expected_fare and
           not (
                v_raw_fare < 1000 and
                p_fare_rate_card_version in (2, 3) and
                p_offered_fare_minor = greatest(v_raw_fare, 1000)
           ) and
           not (
                v_raw_fare < v_policy.metered_minimum_fare_minor and
                p_offered_fare_minor = v_raw_fare
           )
        then
            return public.ride_command_error(
                'FARE_ESTIMATE_MISMATCH',
                'El estimado no coincide con la tarjeta tarifaria autoritativa (esperado: ' || v_expected_fare || ')',
                false
            );
        end if;
    end if;

    perform pg_catalog.pg_advisory_xact_lock(
        pg_catalog.hashtextextended(v_user_id::text || ':' || p_idempotency_key, 0)
    );
    v_request_hash := public.ride_command_hash(jsonb_build_object(
        'command', 'CREATE_REQUEST_V4',
        'trip_id', p_request_id,
        'display_name', p_display_name,
        'country_code', p_country_code,
        'pickup_latitude', p_pickup_latitude,
        'pickup_longitude', p_pickup_longitude,
        'pickup_address', p_pickup_address,
        'destination_latitude', p_destination_latitude,
        'destination_longitude', p_destination_longitude,
        'destination_address', p_destination_address,
        'offered_fare_minor', p_offered_fare_minor,
        'currency', p_currency,
        'payment_method', p_payment_method,
        'fare_mode', p_fare_mode,
        'canonical_fare_minor', v_expected_fare,
        'distance_rate_minor_per_km', p_distance_rate_minor_per_km,
        'time_rate_minor_per_minute', p_time_rate_minor_per_minute,
        'estimated_distance_meters', p_estimated_distance_meters,
        'estimated_duration_seconds', p_estimated_duration_seconds,
        'requested_fare_rate_card_version', p_fare_rate_card_version,
        'fare_rate_card_version', v_policy.version,
        'allows_in_trip_stops', p_allows_in_trip_stops,
        'stops', coalesce(p_stops, '[]'::jsonb),
        'preferences', coalesce(p_preferences, '{}'::jsonb),
        'market_id', coalesce(p_market_id, 'CR_GAM'),
        'service_category_id', coalesce(p_service_category_id, 'STD_RIDE')
    ));
    v_replay := public.ride_command_replay(v_user_id, p_idempotency_key, v_request_hash);
    if v_replay is not null then return v_replay; end if;

    v_base := public.ride_create_request_v2(
        p_request_id, p_display_name, p_country_code,
        p_pickup_latitude, p_pickup_longitude, p_pickup_address,
        p_destination_latitude, p_destination_longitude, p_destination_address,
        v_expected_fare, p_currency, p_payment_method, p_stops, v_child_key
    );
    if not coalesce((v_base ->> 'ok')::boolean, false) then return v_base; end if;

    update public.ride_requests
       set fare_mode = p_fare_mode,
           distance_rate_minor_per_km = p_distance_rate_minor_per_km,
           time_rate_minor_per_minute = p_time_rate_minor_per_minute,
           estimated_distance_meters = p_estimated_distance_meters,
           estimated_duration_seconds = p_estimated_duration_seconds,
           estimated_fare_minor = v_expected_fare,
           fare_rate_card_version = v_policy.version,
           allows_in_trip_stops = p_allows_in_trip_stops,
           fare_breakdown = fare_breakdown || jsonb_build_object(
               'mode', p_fare_mode,
               'estimated_fare_minor', v_expected_fare,
               'base_fare_minor', v_base_fare,
               'distance_rate_minor_per_km', p_distance_rate_minor_per_km,
               'time_rate_minor_per_minute', p_time_rate_minor_per_minute,
               'estimated_distance_meters', p_estimated_distance_meters,
               'estimated_duration_seconds', p_estimated_duration_seconds,
               'rate_card_version', v_policy.version,
               'is_estimate', p_fare_mode = 'METERED_TIME_DISTANCE',
               'preferences', coalesce(p_preferences, '{}'::jsonb)
           )
     where id = p_request_id and passenger_id = v_user_id;

    -- Publish only after the durable request exists. Dispatch materializes
    -- the server-authorized driver exposure rows used by the live-viewer lease.
    begin
        perform public.ride_dispatch_publish_v1(p_request_id, 1::smallint, 3000, 600);
    exception when unique_violation then
        -- A compatible client may already have published wave one.
        null;
    end;

    v_response := public.ride_command_success(jsonb_build_object(
        'status', 'SEARCHING',
        'trip_id', p_request_id,
        'version', 1,
        'offered_fare_minor', v_expected_fare,
        'estimated_fare_minor', v_expected_fare,
        'currency', p_currency,
        'fare_mode', p_fare_mode,
        'rate_card_version', v_policy.version,
        'allows_in_trip_stops', p_allows_in_trip_stops,
        'preferences', coalesce(p_preferences, '{}'::jsonb)
    ));
    return public.ride_record_command_receipt(
        v_user_id, p_request_id, 'CREATE_REQUEST', p_idempotency_key,
        v_request_hash, v_response
    );
end;
$$;

revoke all on function public.ride_create_request_v4(
    uuid, text, text, double precision, double precision, text,
    double precision, double precision, text, bigint, text, text, jsonb,
    text, bigint, bigint, bigint, bigint, bigint, boolean, text, jsonb, text, text
) from public;

grant execute on function public.ride_create_request_v4(
    uuid, text, text, double precision, double precision, text,
    double precision, double precision, text, bigint, text, text, jsonb,
    text, bigint, bigint, bigint, bigint, bigint, boolean, text, jsonb, text, text
) to authenticated;

-- Preserve the legacy v3 RPC contract for installed APKs while routing every
-- standard Costa Rica ride through the same authoritative v4 pricing rules.
create or replace function public.ride_create_request_v3(
    p_request_id uuid,
    p_display_name text,
    p_country_code text,
    p_pickup_latitude double precision,
    p_pickup_longitude double precision,
    p_pickup_address text,
    p_destination_latitude double precision,
    p_destination_longitude double precision,
    p_destination_address text,
    p_offered_fare_minor bigint,
    p_currency text,
    p_payment_method text,
    p_stops jsonb,
    p_fare_mode text,
    p_distance_rate_minor_per_km bigint,
    p_time_rate_minor_per_minute bigint,
    p_estimated_distance_meters bigint,
    p_estimated_duration_seconds bigint,
    p_fare_rate_card_version bigint,
    p_allows_in_trip_stops boolean,
    p_idempotency_key text,
    p_preferences jsonb default '{}'::jsonb
)
returns jsonb
language sql
security definer
set search_path = ''
as $$
    select public.ride_create_request_v4(
        p_request_id, p_display_name, p_country_code,
        p_pickup_latitude, p_pickup_longitude, p_pickup_address,
        p_destination_latitude, p_destination_longitude, p_destination_address,
        p_offered_fare_minor, p_currency, p_payment_method, p_stops,
        p_fare_mode, p_distance_rate_minor_per_km,
        p_time_rate_minor_per_minute, p_estimated_distance_meters,
        p_estimated_duration_seconds, p_fare_rate_card_version,
        p_allows_in_trip_stops, p_idempotency_key, p_preferences,
        'CR_GAM', 'STD_RIDE'
    );
$$;

revoke all on function public.ride_create_request_v3(
    uuid, text, text, double precision, double precision, text,
    double precision, double precision, text, bigint, text, text, jsonb,
    text, bigint, bigint, bigint, bigint, bigint, boolean, text, jsonb
) from public;
grant execute on function public.ride_create_request_v3(
    uuid, text, text, double precision, double precision, text,
    double precision, double precision, text, bigint, text, text, jsonb,
    text, bigint, bigint, bigint, bigint, bigint, boolean, text, jsonb
) to authenticated;

create or replace function public.ride_create_guest_request_v1(
    p_request_id uuid,
    p_display_name text,
    p_guest_name text,
    p_guest_phone_e164 text,
    p_country_code text,
    p_pickup_latitude double precision,
    p_pickup_longitude double precision,
    p_pickup_address text,
    p_destination_latitude double precision,
    p_destination_longitude double precision,
    p_destination_address text,
    p_offered_fare_minor bigint,
    p_currency text,
    p_payment_method text,
    p_stops jsonb,
    p_fare_mode text,
    p_distance_rate_minor_per_km bigint,
    p_time_rate_minor_per_minute bigint,
    p_estimated_distance_meters bigint,
    p_estimated_duration_seconds bigint,
    p_fare_rate_card_version bigint,
    p_allows_in_trip_stops boolean,
    p_idempotency_key text,
    p_preferences jsonb default '{}'::jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_actor uuid := (select auth.uid());
    v_base jsonb;
    v_profile public.guest_ride_profiles%rowtype;
    v_tracking_token text;
begin
    if v_actor is null then
        return public.ride_command_error('UNAUTHENTICATED', 'Autenticación requerida', false);
    end if;
    if char_length(trim(coalesce(p_guest_name, ''))) not between 2 and 120 or
       coalesce(p_guest_phone_e164, '') !~ '^\+[1-9][0-9]{7,14}$'
    then
        return public.ride_command_error(
            'INVALID_GUEST_IDENTITY',
            'Nombre y teléfono internacional del pasajero requeridos',
            false
        );
    end if;

    v_base := public.ride_create_request_v4(
        p_request_id, p_display_name, p_country_code,
        p_pickup_latitude, p_pickup_longitude, p_pickup_address,
        p_destination_latitude, p_destination_longitude, p_destination_address,
        p_offered_fare_minor, p_currency, p_payment_method, p_stops,
        p_fare_mode, p_distance_rate_minor_per_km,
        p_time_rate_minor_per_minute, p_estimated_distance_meters,
        p_estimated_duration_seconds, p_fare_rate_card_version,
        p_allows_in_trip_stops, 'guest-base:' || p_idempotency_key,
        p_preferences, 'CR_GAM', 'STD_RIDE'
    );
    if not coalesce((v_base ->> 'ok')::boolean, false) then
        return v_base;
    end if;

    v_tracking_token := encode(
        extensions.digest(
            p_request_id::text || ':' || v_actor::text || ':' || p_idempotency_key,
            'sha256'
        ),
        'hex'
    );
    insert into public.guest_ride_profiles(
        ride_request_id, requested_by_rider_id, guest_name,
        guest_phone_e164, sms_notifications_enabled, tracking_token
    ) values (
        p_request_id, v_actor, trim(p_guest_name),
        p_guest_phone_e164, true, v_tracking_token
    )
    on conflict (ride_request_id) do nothing
    returning * into v_profile;

    if v_profile.guest_ride_id is null then
        select * into v_profile
          from public.guest_ride_profiles
         where ride_request_id = p_request_id
           and requested_by_rider_id = v_actor
           and guest_name = trim(p_guest_name)
           and guest_phone_e164 = p_guest_phone_e164;
        if not found then
            return public.ride_command_error(
                'GUEST_REQUEST_CONFLICT',
                'La identidad del pasajero no coincide con la solicitud existente',
                false
            );
        end if;
    end if;

    return v_base || jsonb_build_object(
        'guest_ride_id', v_profile.guest_ride_id,
        'guest_name', v_profile.guest_name
    );
end;
$$;

revoke all on function public.ride_create_guest_request_v1(
    uuid, text, text, text, text, double precision, double precision, text,
    double precision, double precision, text, bigint, text, text, jsonb,
    text, bigint, bigint, bigint, bigint, bigint, boolean, text, jsonb
) from public;

grant execute on function public.ride_create_guest_request_v1(
    uuid, text, text, text, text, double precision, double precision, text,
    double precision, double precision, text, bigint, text, text, jsonb,
    text, bigint, bigint, bigint, bigint, bigint, boolean, text, jsonb
) to authenticated;

-- Enforce the floor in storage as well as in the client and create RPC. This
-- covers direct RPC callers and prevents accepting an older pending offer
-- below the newly published minimum.
create or replace function public.ride_enforce_open_bid_offer_floor_v1()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_fare_mode text;
    v_request_currency text;
    v_minimum bigint;
    v_crc_minimum bigint;
begin
    if new.state not in ('PENDING', 'ACCEPTED') then return new; end if;

    select fare_mode, currency
      into v_fare_mode, v_request_currency
      from public.ride_requests
     where id = new.request_id;
    if not found then
        raise exception 'RIDE_REQUEST_NOT_FOUND' using errcode = '23503';
    end if;
    if coalesce(v_fare_mode, 'OPEN_BID') <> 'OPEN_BID' then return new; end if;

    select minimum_fare_minor
      into v_crc_minimum
      from public.mobility_pricing_policies
     where market_id = 'CR_GAM'
       and service_category_id = 'STD_RIDE'
       and version = 4
       and active = true
       and (valid_until is null or valid_until > clock_timestamp())
     limit 1;
    if v_crc_minimum is null then
        raise exception 'RIDE_FARE_POLICY_UNAVAILABLE' using errcode = '55000';
    end if;

    if v_request_currency = 'CRC' then
        v_minimum := v_crc_minimum;
    elsif v_request_currency = 'USD' then
        v_minimum := ceil((v_crc_minimum::numeric * 100) / 500)::bigint;
    else
        raise exception 'RIDE_FARE_CURRENCY_UNSUPPORTED' using errcode = '22023';
    end if;

    if new.currency <> v_request_currency or new.fare_minor < v_minimum then
        raise exception 'RIDE_OFFER_BELOW_MINIMUM: % %', v_minimum, v_request_currency
            using errcode = '23514';
    end if;
    return new;
end;
$$;

revoke all on function public.ride_enforce_open_bid_offer_floor_v1()
    from public, anon, authenticated;
drop trigger if exists ride_open_bid_offer_floor_guard on public.ride_offers;
create trigger ride_open_bid_offer_floor_guard
    before insert or update of request_id, currency, fare_minor, state
    on public.ride_offers
    for each row execute function public.ride_enforce_open_bid_offer_floor_v1();


create table if not exists public.ride_request_live_viewers (
    request_id uuid not null references public.ride_requests(id) on delete cascade,
    driver_id uuid not null references public.ride_profiles(user_id) on delete cascade,
    first_seen_at timestamptz not null default clock_timestamp(),
    last_seen_at timestamptz not null default clock_timestamp(),
    expires_at timestamptz not null,
    primary key (request_id, driver_id),
    check (expires_at > last_seen_at)
);

create index if not exists ride_request_live_viewers_expiry_idx
    on public.ride_request_live_viewers(expires_at);

comment on table public.ride_request_live_viewers is
    'Short-lived, distinct-driver leases proving that an eligible driver card is visibly open.';

alter table public.ride_request_live_viewers enable row level security;
revoke all on public.ride_request_live_viewers from public, anon, authenticated;

create or replace function public.ride_touch_request_viewer_v1(p_request_id uuid)
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_actor uuid := (select auth.uid());
    v_request public.ride_requests%rowtype;
begin
    if v_actor is null then return false; end if;

    select * into v_request
      from public.ride_requests
     where id = p_request_id;
    if not found or v_request.passenger_id = v_actor
       or v_request.assigned_driver_id is not null
       or v_request.state not in ('SEARCHING', 'OFFERED') then
        delete from public.ride_request_live_viewers
         where request_id = p_request_id and driver_id = v_actor;
        return false;
    end if;

    if not exists (
        select 1
          from public.ride_profiles profile
          join public.ride_driver_presence presence
            on presence.driver_id = profile.user_id
          join public.ride_driver_vehicles vehicle
            on vehicle.id = presence.vehicle_id
           and vehicle.driver_id = profile.user_id
         where profile.user_id = v_actor
           and profile.mobility_role in ('DRIVER', 'BOTH')
           and presence.availability in ('AVAILABLE', 'OFFERING')
           and presence.last_seen_at >= clock_timestamp() - interval '90 seconds'
           and vehicle.is_active = true
           and vehicle.verification_status = 'VERIFIED'
    ) then
        delete from public.ride_request_live_viewers
         where request_id = p_request_id and driver_id = v_actor;
        return false;
    end if;

    -- A live-view lease is valid only for a driver the server actually
    -- exposed to this request through the dispatch candidate contract.
    if not exists (
        select 1
          from public.ride_request_exposures exposure
         where exposure.request_id = p_request_id
           and exposure.driver_id = v_actor
           and exposure.expired_at is null
    ) then
        delete from public.ride_request_live_viewers
         where request_id = p_request_id and driver_id = v_actor;
        return false;
    end if;

    delete from public.ride_request_live_viewers
     where request_id = p_request_id and expires_at <= clock_timestamp();

    insert into public.ride_request_live_viewers(
        request_id, driver_id, first_seen_at, last_seen_at, expires_at
    ) values (
        p_request_id, v_actor, clock_timestamp(), clock_timestamp(),
        clock_timestamp() + interval '45 seconds'
    )
    on conflict (request_id, driver_id) do update set
        last_seen_at = excluded.last_seen_at,
        expires_at = excluded.expires_at;

    update public.ride_request_exposures
       set seen_at = coalesce(seen_at, clock_timestamp()),
           opened_at = coalesce(opened_at, clock_timestamp())
     where request_id = p_request_id and driver_id = v_actor;

    return true;
end;
$$;

create or replace function public.ride_stop_request_viewer_v1(p_request_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare v_actor uuid := (select auth.uid());
begin
    if v_actor is null then return; end if;
    delete from public.ride_request_live_viewers
     where request_id = p_request_id and driver_id = v_actor;
end;
$$;

create or replace function public.ride_count_active_request_viewers_v1(p_request_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_actor uuid := (select auth.uid());
    v_passenger_id uuid;
    v_state text;
    v_assigned_driver_id uuid;
    v_count integer;
    v_now timestamptz := clock_timestamp();
begin
    if v_actor is null then raise exception 'Not authenticated'; end if;

    select passenger_id, state, assigned_driver_id
      into v_passenger_id, v_state, v_assigned_driver_id
      from public.ride_requests
     where id = p_request_id;
    if not found then raise exception 'Ride request not found'; end if;
    if v_passenger_id <> v_actor then
        raise exception 'Not authorized';
    end if;

    delete from public.ride_request_live_viewers
     where request_id = p_request_id and expires_at <= v_now;

    if v_state in ('SEARCHING', 'OFFERED') and v_assigned_driver_id is null then
        select count(*)::integer into v_count
          from public.ride_request_live_viewers
         where request_id = p_request_id and expires_at > v_now;
    else
        v_count := 0;
    end if;

    return jsonb_build_object(
        'viewer_count', coalesce(v_count, 0),
        'sampled_at', v_now,
        'lease_seconds', 45
    );
end;
$$;

revoke all on function public.ride_touch_request_viewer_v1(uuid) from public, anon;
revoke all on function public.ride_stop_request_viewer_v1(uuid) from public, anon;
revoke all on function public.ride_count_active_request_viewers_v1(uuid) from public, anon;
grant execute on function public.ride_touch_request_viewer_v1(uuid) to authenticated;
grant execute on function public.ride_stop_request_viewer_v1(uuid) to authenticated;
grant execute on function public.ride_count_active_request_viewers_v1(uuid) to authenticated;


create or replace function public.ride_clear_request_viewers_on_transition()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
    if new.state not in ('SEARCHING', 'OFFERED') or new.assigned_driver_id is not null then
        delete from public.ride_request_live_viewers where request_id = new.id;
    end if;
    return new;
end;
$$;

drop trigger if exists ride_clear_request_viewers_after_transition on public.ride_requests;
create trigger ride_clear_request_viewers_after_transition
    after update of state, assigned_driver_id on public.ride_requests
    for each row execute function public.ride_clear_request_viewers_on_transition();

commit;
