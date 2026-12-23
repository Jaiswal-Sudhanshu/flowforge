-- Idempotent release for global queue and per-tenant concurrency limits.
-- KEYS[1] = global counter key
-- KEYS[2] = tenant counter key
-- KEYS[3] = job slot marker key
-- Returns: 1 if released, 0 if marker was absent (already released).

local deleted = redis.call('DEL', KEYS[3])
if deleted == 0 then
    return 0
end

local g = tonumber(redis.call('GET', KEYS[1]) or '0')
if g > 0 then
    redis.call('DECR', KEYS[1])
end

local t = tonumber(redis.call('GET', KEYS[2]) or '0')
if t > 0 then
    redis.call('DECR', KEYS[2])
end

return 1
