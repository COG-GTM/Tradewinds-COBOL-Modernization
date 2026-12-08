package com.kestrelbank.core.support;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Component;

/** Region-wide ENQ/DEQ resources (e.g. the customer control record, account numbers). */
@Component
public class EnqueueManager {

    private final Map<String, Semaphore> resources = new ConcurrentHashMap<>();

    public void acquire(String resource) {
        resources.computeIfAbsent(resource, r -> new Semaphore(1)).acquireUninterruptibly();
    }

    public void release(String resource) {
        Semaphore s = resources.get(resource);
        if (s != null) {
            s.release();
        }
    }
}
