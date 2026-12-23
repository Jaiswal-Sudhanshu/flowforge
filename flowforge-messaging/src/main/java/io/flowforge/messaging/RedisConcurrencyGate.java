package io.flowforge.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Atomic Redis Lua implementation of {@link ConcurrencyGate}.
 * See docs/adr/0004-redis-concurrency-gates-and-lua.md.
 */
@Component
public class RedisConcurrencyGate implements ConcurrencyGate {
    private static final Logger log = LoggerFactory.getLogger(RedisConcurrencyGate.class);
    private static final String DEFAULT_TTL_SECONDS = "3600";

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<Long> acquireScript;
    private final DefaultRedisScript<Long> releaseScript;

    public RedisConcurrencyGate(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.acquireScript = loadScript("scripts/acquire_slot.lua");
        this.releaseScript = loadScript("scripts/release_slot.lua");
    }

    @Override
    public boolean tryAcquire(UUID jobId, String queueName, String tenantId, int maxGlobal, int maxPerTenant) {
        try {
            Long result = redisTemplate.execute(
                    acquireScript,
                    List.of(globalKey(queueName), tenantKey(queueName, tenantId), markerKey(jobId)),
                    String.valueOf(maxGlobal),
                    String.valueOf(maxPerTenant),
                    DEFAULT_TTL_SECONDS
            );
            return Long.valueOf(1L).equals(result);
        } catch (RuntimeException ex) {
            log.warn("Redis concurrency acquire failed for job={} queue={}: {}", jobId, queueName, ex.getMessage());
            return false;
        }
    }

    @Override
    public void release(UUID jobId, String queueName, String tenantId) {
        try {
            redisTemplate.execute(
                    releaseScript,
                    List.of(globalKey(queueName), tenantKey(queueName, tenantId), markerKey(jobId))
            );
        } catch (RuntimeException ex) {
            log.warn("Redis concurrency release failed for job={} queue={}: {}", jobId, queueName, ex.getMessage());
        }
    }

    @Override
    public void reconcile(String queueName, String tenantId, long activeGlobal, long activeTenant) {
        try {
            redisTemplate.opsForValue().set(globalKey(queueName), String.valueOf(Math.max(0L, activeGlobal)));
            if (tenantId != null && !tenantId.isBlank()) {
                redisTemplate.opsForValue().set(tenantKey(queueName, tenantId), String.valueOf(Math.max(0L, activeTenant)));
            }
        } catch (RuntimeException ex) {
            log.warn("Redis concurrency reconcile failed for queue={}: {}", queueName, ex.getMessage());
        }
    }

    private static String globalKey(String queueName) {
        return "ff:conc:queue:" + queueName;
    }

    private static String tenantKey(String queueName, String tenantId) {
        return "ff:conc:queue:" + queueName + ":tenant:" + tenantId;
    }

    private static String markerKey(UUID jobId) {
        return "ff:conc:job:" + jobId;
    }

    private static DefaultRedisScript<Long> loadScript(String classpathLocation) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(classpathLocation));
        script.setResultType(Long.class);
        return script;
    }
}
