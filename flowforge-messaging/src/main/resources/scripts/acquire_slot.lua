-- Atomic acquire for global queue and per-tenant concurrency limits.
-- KEYS[1] = global counter key (e.g. ff:conc:queue:{queue})
-- KEYS[2] = tenant counter key (e.g. ff:conc:queue:{queue}:tenant:{tenant})
-- KEYS[3] = job slot marker key (e.g. ff:conc:job:{jobId})
-- ARGV[1] = maxGlobalConcurrency
-- ARGV[2] = maxPerTenantConcurrency
-- ARGV[3] = markerTtlSeconds
-- Returns: 1 if acquired (or already held by this job), 0 if saturated.

if redis.call('EXISTS', KEYS[3]) == 1 then
    return 1
end

local globalCap = tonumber(ARGV[1])
local tenantCap = tonumber(ARGV[2])
local ttlSeconds = tonumber(ARGV[3])

local currentGlobal = tonumber(redis.call('GET', KEYS[1]) or '0')
if currentGlobal >= globalCap then
    return 0
end

local currentTenant = tonumber(redis.call('GET', KEYS[2]) or '0')
if currentTenant >= tenantCap then
    return 0
end

redis.call('INCR', KEYS[1])
redis.call('INCR', KEYS[2])
redis.call('SET', KEYS[3], '1', 'EX', ttlSeconds)
return 1
