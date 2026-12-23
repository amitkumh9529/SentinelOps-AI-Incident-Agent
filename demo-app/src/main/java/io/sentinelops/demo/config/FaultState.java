package io.sentinelops.demo.config;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tracks active fault-injection flags and manages the background heap leak simulation.
 */
@Component
public class FaultState {

    private final AtomicBoolean errorEnabled = new AtomicBoolean(false);
    private final AtomicBoolean latencyEnabled = new AtomicBoolean(false);
    private final AtomicBoolean memoryLeakEnabled = new AtomicBoolean(false);
    private final AtomicBoolean downstreamEnabled = new AtomicBoolean(false);

    private final List<byte[]> memoryLeakHolder = new ArrayList<>();

    public boolean isErrorEnabled() {
        return errorEnabled.get();
    }

    public void setErrorEnabled(boolean enabled) {
        this.errorEnabled.set(enabled);
    }

    public boolean isLatencyEnabled() {
        return latencyEnabled.get();
    }

    public void setLatencyEnabled(boolean enabled) {
        this.latencyEnabled.set(enabled);
    }

    public boolean isMemoryLeakEnabled() {
        return memoryLeakEnabled.get();
    }

    public void setMemoryLeakEnabled(boolean enabled) {
        this.memoryLeakEnabled.set(enabled);
        if (enabled) {
            startMemoryLeak();
        }
    }

    public boolean isDownstreamEnabled() {
        return downstreamEnabled.get();
    }

    public void setDownstreamEnabled(boolean enabled) {
        this.downstreamEnabled.set(enabled);
    }

    public List<String> getActiveFaults() {
        List<String> faults = new ArrayList<>();
        if (errorEnabled.get()) faults.add("error");
        if (latencyEnabled.get()) faults.add("latency");
        if (memoryLeakEnabled.get()) faults.add("memory_leak");
        if (downstreamEnabled.get()) faults.add("downstream");
        return faults;
    }

    public void reset() {
        errorEnabled.set(false);
        latencyEnabled.set(false);
        memoryLeakEnabled.set(false);
        downstreamEnabled.set(false);
        memoryLeakHolder.clear();
        System.gc();
    }

    private void startMemoryLeak() {
        Thread leakThread = new Thread(() -> {
            while (memoryLeakEnabled.get()) {
                try {
                    memoryLeakHolder.add(new byte[10 * 1024 * 1024]);
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (OutOfMemoryError e) {
                    memoryLeakEnabled.set(false);
                    break;
                }
            }
        }, "memory-leak-thread");
        leakThread.setDaemon(true);
        leakThread.start();
    }
}
