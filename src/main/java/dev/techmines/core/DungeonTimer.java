package dev.techmines.core;

/** Real-time stopwatch based on System.nanoTime (via Clock). Not tied to game ticks. */
public final class DungeonTimer {
    private boolean running;
    private long startNano;
    private long frozenMs;

    public void start(long nowNano) { running = true; startNano = nowNano; frozenMs = 0; }

    public long stop(long nowNano) {
        if (running) { frozenMs = (nowNano - startNano) / 1_000_000L; running = false; }
        return frozenMs;
    }

    public void reset() { running = false; frozenMs = 0; }
    public boolean isRunning() { return running; }
    public long elapsedMs(long nowNano) { return running ? (nowNano - startNano) / 1_000_000L : frozenMs; }
}
