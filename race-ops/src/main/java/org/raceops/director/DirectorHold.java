package org.raceops.director;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * The operator's hold on the director. While it is on, the director starts nothing,
 * proposes nothing and applies no queued look: the stage stays where the operator put
 * it, which is what a room still scanning QR codes needs. Watching continues, so the
 * console keeps its live numbers, and decisions the operator makes on a pending card
 * still run — the hold freezes the director, not the operator.
 *
 * <p>The state lives in memory only, so a restart of this app releases the hold.
 */
@ApplicationScoped
public class DirectorHold {

    /** When the hold was set, epoch milliseconds; 0 while the director is free to act. */
    private volatile long heldSince;

    public void hold() {
        heldSince = System.currentTimeMillis();
    }

    public void resume() {
        heldSince = 0;
    }

    public boolean held() {
        return heldSince != 0;
    }

    /**
     * @return when the operator set the hold, epoch milliseconds, or 0 while free
     */
    public long heldSince() {
        return heldSince;
    }
}
