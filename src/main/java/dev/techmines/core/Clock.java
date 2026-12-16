package dev.techmines.core;

/** Time source. nanoTime is for the dungeon timer (monotonic); epochMillis is for anything that must survive restarts. */
public interface Clock {
    long nanoTime();
    long epochMillis();

    Clock SYSTEM = new Clock() {
        @Override public long nanoTime() { return System.nanoTime(); }
        @Override public long epochMillis() { return System.currentTimeMillis(); }
    };
}
