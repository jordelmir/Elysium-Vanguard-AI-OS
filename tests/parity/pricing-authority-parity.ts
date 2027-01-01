#!/usr/bin/env node

import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

interface PricingFixture {
  label: string;
  marketId: string;
  serviceCategoryId: string;
  rateCardVersion: number;
  currency: string;
  currencyDecimalPlaces: number;
  baseFareMinor: number;
  distanceRateMinorPerKm: number;
  timeRateMinorPerMinute: number;
  minimumFareMinor: number;
  meteredMinimumFareMinor: number;
  bookingFeeMinor: number;
  platformCommissionBasisPoints: number;
}

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const fixturePath = process.argv[2] ?? 'tests/parity/fixtures/crc-ride-pricing-v4.json';
const fixture = JSON.parse(readFileSync(resolve(repoRoot, fixturePath), 'utf8')) as PricingFixture;

function source(path: string): string {
  return readFileSync(resolve(repoRoot, path), 'utf8');
}

function expectMatch(text: string, pattern: RegExp, description: string): RegExpMatchArray {
  const match = text.match(pattern);
  if (!match) throw new Error(`Pricing parity violation: ${description}`);
  return match;
}

function expectEqual(actual: string | number, expected: string | number, description: string): void {
  if (actual !== expected) {
    throw new Error(`Pricing parity violation: ${description}; expected=${expected}, actual=${actual}`);
  }
}

const currencySource = source('android/app/src/main/kotlin/com/elysium369/meet/core/money/CurrencyCode.kt');
const fareEngineSource = source('android/app/src/main/kotlin/com/elysium369/meet/ride/domain/RideFareEngine.kt');
const migrationsDir = resolve(repoRoot, 'supabase/migrations');
const policyMigration = source('supabase/migrations/20260922090000_crc_ride_pricing_authority_parity.sql');
const v4MeteredGuardMigration = source('supabase/migrations/20260927233000_ride_v4_metered_minimum_guard.sql');
const currentRideFarePolicy = source('supabase/migrations/20261114100000_ride_floor_900_and_live_viewers.sql');
const commissionMigration = source('supabase/migrations/20260920110000_ride_authority_and_completion_audit.sql');

const crcDecimals = Number(expectMatch(currencySource, /CRC\("₡",\s*(\d+)\)/, 'CRC decimalPlaces is missing')[1]);
const androidDistance = Number(expectMatch(fareEngineSource, /CRC_DISTANCE_RATE_MINOR_PER_KM\s*=\s*(\d+)L/, 'Android distance rate is missing')[1]);
const androidTime = Number(expectMatch(fareEngineSource, /CRC_TIME_RATE_MINOR_PER_MINUTE\s*=\s*(\d+)L/, 'Android time rate is missing')[1]);
const minimumFare = fixture.minimumFareMinor;
const meteredMinimumFare = fixture.meteredMinimumFareMinor;
const normalizedCurrentRideFarePolicy = currentRideFarePolicy.replace(/\s+/g, ' ');
const currentRateCard = expectMatch(
  normalizedCurrentRideFarePolicy,
  /VALUES \( 'CR_GAM', 'STD_RIDE', 4, 'CRC', 0, (\d+), 1000, (\d+), 60, 900, 0, 0, 0, 10000, TRUE, 900,/i,
  'v4 server rate card is missing the from-zero rates and ₡900 floors',
);
const serverDistance = Number(currentRateCard[1]) * 1000 / 1000;
const serverTime = Number(currentRateCard[2]) * 60 / 60;

expectEqual(crcDecimals, fixture.currencyDecimalPlaces, 'CRC decimalPlaces drifted');
expectEqual(androidDistance, fixture.distanceRateMinorPerKm, 'Android distance rate drifted');
expectEqual(androidTime, fixture.timeRateMinorPerMinute, 'Android time rate drifted');
const androidMeteredMinimum = Number(expectMatch(fareEngineSource, /CRC_METERED_MINIMUM_FARE_MINOR\s*=\s*([\d_]+)L/, 'Android metered minimum is missing')[1].replaceAll('_', ''));
expectEqual(androidMeteredMinimum, fixture.meteredMinimumFareMinor, 'Android metered minimum drifted');
expectEqual(serverDistance, fixture.distanceRateMinorPerKm, 'v4 server distance rate drifted');
expectEqual(serverTime, fixture.timeRateMinorPerMinute, 'v4 server time rate drifted');
expectMatch(currentRideFarePolicy, new RegExp(`RIDE_FARE_RATE_CARD=${fixture.marketId}\\|${fixture.serviceCategoryId}\\|${fixture.rateCardVersion}\\|${fixture.currency}\\|${fixture.baseFareMinor}\\|${fixture.distanceRateMinorPerKm}\\|${fixture.timeRateMinorPerMinute}\\|${fixture.minimumFareMinor}\\|${fixture.meteredMinimumFareMinor}`), 'active fare card or minimums drifted');
expectMatch(currentRideFarePolicy, /p_distance_rate_minor_per_km\s*<>\s*v_expected_dist_rate/, 'v4 server distance-rate guard is missing');
expectMatch(currentRideFarePolicy, /p_time_rate_minor_per_minute\s*<>\s*v_expected_time_rate/, 'v4 server time-rate guard is missing');
expectMatch(currentRideFarePolicy, /v_expected_dist_rate\s*:=\s*\(v_policy\.per_meter_numerator\s*\*\s*1000\)\s*\/\s*v_policy\.per_meter_denominator/, 'v4 distance rate derivation drifted');
expectMatch(currentRideFarePolicy, /v_expected_time_rate\s*:=\s*\(v_policy\.per_second_numerator\s*\*\s*60\)\s*\/\s*v_policy\.per_second_denominator/, 'v4 time rate derivation drifted');
expectMatch(currentRideFarePolicy, /v_raw_fare\s*:=\s*v_base_fare\s*\+\s*v_dist_fare\s*\+\s*v_time_fare/, 'v4 raw metered total no longer starts from zero');
expectMatch(currentRideFarePolicy, /v_expected_fare\s*:=\s*greatest\(v_raw_fare,\s*v_policy\.metered_minimum_fare_minor\)/, 'v4 bypasses the metered minimum');
expectMatch(v4MeteredGuardMigration, /v_expected_fare\s*:=\s*greatest\(v_raw_fare,\s*v_policy\.metered_minimum_fare_minor\)/, 'historical v3 metered guard was removed');
expectMatch(currentRideFarePolicy, /v_open_bid_minimum\s*:=\s*v_policy\.minimum_fare_minor/, 'OPEN_BID floor is not enforced by the active v4 RPC');
expectMatch(currentRideFarePolicy, /v_open_bid_minimum\s*:=\s*ceil\(\(v_policy\.minimum_fare_minor::numeric\s*\*\s*100\)\s*\/\s*500\)::bigint/, 'USD OPEN_BID floor does not follow the Costa Rica reference');

const policyMarker = [
  fixture.marketId,
  fixture.serviceCategoryId,
  2,
  fixture.currency,
  fixture.baseFareMinor,
  fixture.distanceRateMinorPerKm,
  fixture.timeRateMinorPerMinute,
  0,
  fixture.bookingFeeMinor,
  fixture.platformCommissionBasisPoints,
].join('|');
expectMatch(policyMigration, new RegExp(`PRICING_PARITY_RATE_CARD=${policyMarker.replaceAll('|', '\\|')}`), 'canonical SQL rate-card marker drifted');
expectMatch(policyMigration, /UPDATE public\.mobility_pricing_policies[\s\S]*active = FALSE[\s\S]*market_id = 'CR_GAM'[\s\S]*service_category_id = 'STD_RIDE'/, 'legacy active STD_RIDE policies are not retired');
const normalizedPolicySql = policyMigration.replace(/\s+/g, ' ');
expectMatch(
  normalizedPolicySql,
  /VALUES \( 'CR_GAM', 'STD_RIDE', 2, 'CRC', 0, 300, 1000, 60, 60, 0, 0, 0, 0, 10000, TRUE \)/,
  'canonical SQL rate-card values drifted',
);
expectMatch(currentRideFarePolicy, /minimum_fare_minor\s*=\s*excluded\.minimum_fare_minor[\s\S]*metered_minimum_fare_minor\s*=\s*excluded\.metered_minimum_fare_minor/, 'active rate card does not enforce both ₡900 fare floors');
expectMatch(commissionMigration, new RegExp(`commission_basis_points',\\s*${fixture.platformCommissionBasisPoints}`), 'server commission drifted from canonical 5%');

const canonical = `currency=${fixture.currency};decimalPlaces=${crcDecimals};base=${fixture.baseFareMinor};distancePerKm=${androidDistance};timePerMinute=${androidTime};minimum=${minimumFare};meteredMinimum=${meteredMinimumFare};commissionBps=${fixture.platformCommissionBasisPoints};rateCardVersion=${fixture.rateCardVersion}`;
console.log(`[OK] ${fixture.label}`);
console.log(`  canonical: ${canonical}`);
