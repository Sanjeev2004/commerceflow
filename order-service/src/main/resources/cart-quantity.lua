-- Atomically cap one cart line. Returns the new quantity, or -1 when the line would pass the cap.
local current = tonumber(redis.call('HGET', KEYS[1], ARGV[1]) or '0')
local delta = tonumber(ARGV[2])
local maxQty = tonumber(ARGV[3])
local ttl = tonumber(ARGV[4])
if current == nil or delta == nil or maxQty == nil or current < 0 or delta < 1 or current + delta > maxQty then
  return -1
end
local updated = redis.call('HINCRBY', KEYS[1], ARGV[1], delta)
if ttl ~= nil and ttl > 0 then
  redis.call('EXPIRE', KEYS[1], ttl)
end
return updated
