-- Keep the fare-mode contract authoritative: driver counteroffers belong only
-- to the passenger's explicit OPEN_BID / “Pon tu precio” request.
CREATE OR REPLACE FUNCTION public.ride_submit_offer_v2(p_request_id uuid, p_offer_id uuid, p_vehicle_id uuid, p_fare_minor bigint, p_currency text, p_eta_seconds integer, p_expected_version bigint, p_idempotency_key text)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
    v_user_id uuid := (select auth.uid());
    v_request public.ride_requests%rowtype;
    v_vehicle public.ride_driver_vehicles%rowtype;
    v_offer public.ride_offers%rowtype;
    v_request_hash text;
    v_replay jsonb;
    v_response jsonb;
    v_from_state text;
begin
    if v_user_id is null then
        return public.ride_command_error(
            'UNAUTHENTICATED', 'Autenticación requerida', false
        );
    end if;
    if p_offer_id is null or
       coalesce(p_fare_minor, 0) <= 0 or
       coalesce(p_currency, '') !~ '^[A-Z]{3}$' or
       p_eta_seconds is not null and p_eta_seconds not between 0 and 86400 or
       coalesce(p_expected_version, 0) <= 0 or
       coalesce(p_idempotency_key, '') !~ '^[A-Za-z0-9._:-]{16,128}$'
    then
        return public.ride_command_error(
            'VALIDATION_ERROR', 'Oferta inválida', false
        );
    end if;

    perform pg_catalog.pg_advisory_xact_lock(
        pg_catalog.hashtextextended(
            v_user_id::text || ':' || p_idempotency_key,
            0
        )
    );
    v_request_hash := public.ride_command_hash(jsonb_build_object(
        'command', 'SUBMIT_OFFER',
        'trip_id', p_request_id,
        'offer_id', p_offer_id,
        'vehicle_id', p_vehicle_id,
        'fare_minor', p_fare_minor,
        'currency', p_currency,
        'eta_seconds', p_eta_seconds,
        'expected_version', p_expected_version
    ));
    v_replay := public.ride_command_replay(
        v_user_id, p_idempotency_key, v_request_hash
    );
    if v_replay is not null then
        return v_replay;
    end if;

    select r.*
      into v_request
      from public.ride_requests r
     where r.id = p_request_id
     for update;
    if not found then
        return public.ride_command_error('NOT_FOUND', 'Viaje no encontrado', false);
    end if;
    if v_request.state not in ('SEARCHING', 'OFFERED') or
       v_request.assigned_driver_id is not null
    then
        return public.ride_command_error(
            'RIDE_NOT_AVAILABLE', 'El viaje ya no acepta ofertas', false
        );
    end if;
    if v_request.version <> p_expected_version then
        return public.ride_command_error(
            'VERSION_CONFLICT', 'La versión del viaje cambió', true,
            jsonb_build_object('current_version', v_request.version)
        );
    end if;
    if v_request.currency <> p_currency then
        return public.ride_command_error(
            'CURRENCY_MISMATCH', 'La moneda de la oferta no coincide', false
        );
    end if;
    if coalesce(v_request.fare_mode, 'OPEN_BID') <> 'OPEN_BID' then
        return public.ride_command_error(
            'FARE_MODE_NOT_NEGOTIABLE',
            'Tiempo y distancia usa la tarifa medida; no admite contraofertas',
            false
        );
    end if;
    v_from_state := v_request.state;

    select v.*
      into v_vehicle
      from public.ride_driver_vehicles v
     where v.id = p_vehicle_id
       and v.driver_id = v_user_id
     for update;
    if not found or not v_vehicle.is_active or v_vehicle.verification_status <> 'VERIFIED' then
        return public.ride_command_error('VERIFIED_ACTIVE_VEHICLE_REQUIRED', 'Vehículo activo verificado requerido', false);
    end if;
    if not public.elysium_provider_eligible_v1(v_user_id) then
        return public.ride_command_error('VERIFIED_PROVIDER_REQUIRED', 'Prestador verificado requerido', false);
    end if;

    insert into public.ride_offers(
        id, request_id, driver_id, vehicle_id, fare_minor,
        currency, eta_seconds, state, updated_at
    )
    values (
        p_offer_id, p_request_id, v_user_id, p_vehicle_id, p_fare_minor,
        p_currency, p_eta_seconds, 'PENDING', now()
    )
    on conflict (request_id, driver_id) do update
       set id = excluded.id,
           vehicle_id = excluded.vehicle_id,
           fare_minor = excluded.fare_minor,
           currency = excluded.currency,
           eta_seconds = excluded.eta_seconds,
           state = 'PENDING',
           updated_at = now()
     where public.ride_offers.state in ('PENDING', 'WITHDRAWN')
    returning * into v_offer;
    if not found then
        return public.ride_command_error(
            'OFFER_FINALIZED', 'La oferta ya fue resuelta', false
        );
    end if;

    update public.ride_requests
       set state = 'OFFERED',
           version = version + 1,
           updated_at = now()
     where id = p_request_id
       and version = p_expected_version
    returning * into v_request;
    if not found then
        raise exception using
            errcode = '40001',
            message = 'Concurrent offer invariant violated';
    end if;

    insert into public.ride_trip_events(
        trip_id, actor_id, event_type, from_state, to_state,
        payload, idempotency_key
    )
    values (
        p_request_id, v_user_id, 'DRIVER_OFFER_SUBMITTED',
        v_from_state, 'OFFERED',
        jsonb_build_object(
            'offer_id', v_offer.id,
            'vehicle_id', p_vehicle_id,
            'fare_minor', p_fare_minor,
            'currency', p_currency,
            'eta_seconds', p_eta_seconds,
            'version', v_request.version
        ),
        p_idempotency_key
    );

    v_response := public.ride_command_success(jsonb_build_object(
        'status', 'OFFERED',
        'trip_id', p_request_id,
        'offer_id', v_offer.id,
        'version', v_request.version
    ));
    return public.ride_record_command_receipt(
        v_user_id, p_request_id, 'SUBMIT_OFFER', p_idempotency_key,
        v_request_hash, v_response
    );
end;
$function$;

revoke all on function public.ride_submit_offer_v2(uuid,uuid,uuid,bigint,text,integer,bigint,text) from public,anon;
grant execute on function public.ride_submit_offer_v2(uuid,uuid,uuid,bigint,text,integer,bigint,text) to authenticated;
