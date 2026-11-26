-- 滑动窗口限流：用 ZSET 记录窗口内每次请求的时间戳
-- KEYS[1] 限流 key；ARGV[1] 当前毫秒；ARGV[2] 窗口毫秒；ARGV[3] 上限；ARGV[4] 本次请求的唯一成员
-- 整段脚本在 Redis 中原子执行，不会出现"两个请求同时读到 4、都放行"的情况
local key = KEYS[1]
local now = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local limit = tonumber(ARGV[3])
redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
local count = redis.call('ZCARD', key)
if count >= limit then
    return 0
end
redis.call('ZADD', key, now, ARGV[4])
redis.call('PEXPIRE', key, window)
return 1
