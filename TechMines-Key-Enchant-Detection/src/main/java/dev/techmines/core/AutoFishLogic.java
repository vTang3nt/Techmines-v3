package dev.techmines.core;

import java.util.Random;

/**
 * Decides WHEN to reel in and recast. Contains no Minecraft code: the game layer reports what it sees
 * (hook in water? BITE prompt visible? may we act?) and performs the click this class asks for.
 *
 * Cycle: cast -> wait for BITE -> random reaction delay -> reel -> recast delay -> cast -> ...
 * A pending reel is cancelled if the prompt disappears first.
 */
public final class AutoFishLogic {
    public enum Action { NONE, REEL, CAST }
    public enum State { OFF, WAIT_BITE, PENDING_REEL, RECAST_WAIT, CAST_SETTLE }
    public record Inputs(boolean canAct, boolean hookPresent, boolean promptVisible) {}

    private static final long MS = 1_000_000L;
    private static final int MAX_WINDOW_MS = 900; // the prompt lasts about a second

    private final Settings s;
    private final Random rnd;
    private State state = State.OFF;
    private long reelAt, recastAt, settleUntil;
    private long lastDelayMs;
    private boolean biteEvent;

    public AutoFishLogic(Settings s, Random rnd) { this.s = s; this.rnd = rnd; }

    public State state() { return state; }
    public long lastDelayMs() { return lastDelayMs; }
    public boolean isEnabled() { return state != State.OFF; }

    /** True once per newly seen BITE prompt (used for test-mode reporting). */
    public boolean consumeBiteEvent() { boolean b = biteEvent; biteEvent = false; return b; }

    public void setEnabled(boolean on, long now, boolean hookPresent) {
        biteEvent = false;
        if (!on) { state = State.OFF; return; }
        if (hookPresent) state = State.WAIT_BITE;
        else { state = State.RECAST_WAIT; recastAt = now + recastDelayNs(); }
    }

    public Action tick(long now, Inputs in) {
        if (state == State.OFF) return Action.NONE;
        if (!in.canAct()) { // menu open etc: pause, drop any scheduled click
            if (state == State.PENDING_REEL) state = in.hookPresent() ? State.WAIT_BITE : State.RECAST_WAIT;
            return Action.NONE;
        }
        switch (state) {
            case WAIT_BITE -> {
                if (!in.hookPresent()) { state = State.RECAST_WAIT; recastAt = now + recastDelayNs(); }
                else if (in.promptVisible()) {
                    long d = reactionDelayMs();
                    lastDelayMs = d;
                    reelAt = now + d * MS;
                    state = State.PENDING_REEL;
                    biteEvent = true;
                }
            }
            case PENDING_REEL -> {
                if (!in.hookPresent()) { state = State.RECAST_WAIT; recastAt = now + recastDelayNs(); }
                else if (!in.promptVisible()) state = State.WAIT_BITE; // prompt vanished first: cancel
                else if (now >= reelAt) {
                    state = State.RECAST_WAIT;
                    recastAt = now + recastDelayNs();
                    return Action.REEL;
                }
            }
            case RECAST_WAIT -> {
                if (in.hookPresent()) {
                    if (now - recastAt > 3_000L * MS) state = State.WAIT_BITE; // reel did not take; watch again
                } else if (now >= recastAt) {
                    state = State.CAST_SETTLE;
                    settleUntil = now + 1_500L * MS;
                    return Action.CAST;
                }
            }
            case CAST_SETTLE -> {
                if (in.hookPresent()) state = State.WAIT_BITE;
                else if (now >= settleUntil) { state = State.RECAST_WAIT; recastAt = now + recastDelayNs(); }
            }
            default -> { }
        }
        return Action.NONE;
    }

    private long reactionDelayMs() {
        int min = Math.max(0, Math.min(s.autoFishMinDelayMs, MAX_WINDOW_MS));
        int max = Math.max(min, Math.min(s.autoFishMaxDelayMs, MAX_WINDOW_MS));
        return min + rnd.nextInt(max - min + 1);
    }

    private long recastDelayNs() {
        long base = Math.max(100, s.autoFishRecastDelayMs);
        return (base + rnd.nextInt(251)) * MS;
    }
}
