package com.campus.qa.service;

import com.campus.qa.common.ApiException;
import org.springframework.stereotype.Component;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/** Single-process document coordination. Entries live only while in use or awaited. */
@Component
public class DocumentOperationLocks {
    private final ConcurrentHashMap<Long, Entry> entries = new ConcurrentHashMap<>();

    public Lease acquire(Long id) { return acquire(id, true); }
    public Lease tryAcquire(Long id) { return acquire(id, false); }

    private Lease acquire(Long id, boolean wait) {
        Entry entry = entries.compute(id, (key, current) -> {
            Entry selected = current == null ? new Entry() : current;
            selected.users++;
            return selected;
        });
        boolean acquired = false;
        try {
            if (wait) { entry.lock.lock(); acquired = true; }
            else acquired = entry.lock.tryLock();
            if (!acquired) throw new ApiException(409, "该资料正在处理中，请完成后再操作");
            return new Lease(id, entry);
        } finally {
            if (!acquired) releaseReference(id, entry);
        }
    }

    private void releaseReference(Long id, Entry entry) {
        entries.compute(id, (key, current) -> {
            if (current != entry) throw new IllegalStateException("文档操作锁状态异常");
            return --entry.users == 0 ? null : entry;
        });
    }

    private static final class Entry {
        final ReentrantLock lock = new ReentrantLock();
        int users;
    }

    public final class Lease implements AutoCloseable {
        private final Long id;
        private final Entry entry;
        private boolean closed;
        private Lease(Long id, Entry entry) { this.id = id; this.entry = entry; }
        @Override public void close() {
            if (closed) return;
            closed = true;
            entry.lock.unlock();
            releaseReference(id, entry);
        }
    }
}
