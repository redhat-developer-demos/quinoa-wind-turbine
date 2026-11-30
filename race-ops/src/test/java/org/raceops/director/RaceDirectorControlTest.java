package org.raceops.director;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.raceops.RaceOpsConfig;
import org.raceops.analytics.EngagementService;
import org.raceops.mcp.AdminRaceClient;
import org.raceops.mesh.MeshClient;
import org.raceops.metrics.DirectorMetrics;
import org.raceops.monitor.CurrentRace;
import org.raceops.monitor.OpsBroadcaster;
import org.raceops.monitor.RaceSnapshotEvent;
import org.raceops.model.RaceSnapshot;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two brakes on the director's own acting: the operator hold and the window a reset
 * opens. Both exist because a live demo has moments where the stage must hold still —
 * the room is still joining, or the operator just reset to restyle — and a director that
 * restarts the heat on its own ruins them. What the operator does by hand (a manual start,
 * approving a card) is never blocked, only the director's own decisions are.
 */
class RaceDirectorControlTest {

    /**
     * Only the knobs the start rule and the proposals read; the rest is never called with
     * the mesh and the watcher off.
     */
    private static final class TestConfig implements RaceOpsConfig {
        final int postResetHoldSeconds;

        TestConfig(int postResetHoldSeconds) {
            this.postResetHoldSeconds = postResetHoldSeconds;
        }

        @Override
        public boolean directorEnabled() {
            return true;
        }

        @Override
        public int minPlayersPerTeam() {
            return 2;
        }

        @Override
        public int plateauSeconds() {
            return 20;
        }

        @Override
        public int postResetHoldSeconds() {
            return postResetHoldSeconds;
        }

        @Override
        public int boostDeficitPercent() {
            return 15;
        }

        @Override
        public String resourceUri() {
            return "race://current";
        }

        @Override
        public boolean watcherEnabled() {
            return false;
        }

        @Override
        public int analyticsWindowSeconds() {
            return 5;
        }

        @Override
        public boolean aiEnabled() {
            return false;
        }

        @Override
        public boolean meshEnabled() {
            return false;
        }

        @Override
        public String eventName() {
            return "a test event";
        }

        @Override
        public String audience() {
            return "a test audience";
        }

        @Override
        public Analyst analyst() {
            return null;
        }

        @Override
        public Creative creative() {
            return null;
        }

        @Override
        public MeshTls meshTls() {
            return null;
        }
    }

    /** Records what the director did to the game, without a game. */
    private static final class RecordingAdmin extends AdminRaceClient {
        int starts;
        String lastTheme;

        RecordingAdmin() {
            super(null, null, new DirectorMetrics(new SimpleMeterRegistry()));
        }

        @Override
        public String start() {
            starts++;
            return "Started";
        }

        @Override
        public List<ThemeOption> listThemes() {
            return List.of(new ThemeOption("atlanta", "Atlanta"), new ThemeOption("space", "Space"));
        }

        @Override
        public String activeTheme() {
            return "default";
        }

        @Override
        public String applyPresetTheme(String presetId) {
            lastTheme = presetId;
            return "Theme applied";
        }
    }

    private static final class UnusedMesh extends MeshClient {
        UnusedMesh() {
            super(null, null, null, null, new ObjectMapper());
        }
    }

    /**
     * A director with everything it needs and nothing it can reach: the executor collects
     * its tasks instead of running them, so a test decides when (and whether) a decision
     * lands.
     */
    private static final class Harness {
        final RecordingAdmin admin = new RecordingAdmin();
        final CurrentRace currentRace = new CurrentRace();
        final ProposalService proposals;
        final DirectorHold hold = new DirectorHold();
        final RaceDirector director;
        final List<Runnable> decisions = new ArrayList<>();
        private final List<RaceSnapshot> window = new ArrayList<>();
        private long clock = System.currentTimeMillis() - 90_000;

        Harness(int postResetHoldSeconds) {
            DirectorMetrics metrics = new DirectorMetrics(new SimpleMeterRegistry());
            MeshClient mesh = new UnusedMesh();
            proposals = new ProposalService(admin, currentRace, metrics, mesh);
            EngagementService engagement = new EngagementService(mesh, decisions::add,
                new OpsBroadcaster(), new ObjectMapper(), false);
            director = new RaceDirector(admin, new TestConfig(postResetHoldSeconds), proposals,
                new DirectorHealth(metrics), metrics, engagement, mesh, decisions::add, hold);
        }

        /** Feeds the director one snapshot, quiet long enough that only the brakes can hold a start back. */
        void snapshot(String raceId, String status, double... distances) {
            clock += 5_000;
            List<RaceSnapshot.Team> teams = new ArrayList<>();
            for (int i = 0; i < distances.length; i++) {
                teams.add(new RaceSnapshot.Team(i + 1, i + 1, 3, 0, distances[i], null));
            }
            RaceSnapshot snapshot = new RaceSnapshot(raceId, status, 0, clock, null, teams, List.of());
            window.add(snapshot);
            currentRace.update(raceId, status);
            director.onSnapshot(new RaceSnapshotEvent(snapshot, List.copyOf(window)));
        }

        void runPendingDecisions() {
            List<Runnable> pending = List.copyOf(decisions);
            decisions.clear();
            pending.forEach(Runnable::run);
        }
    }

    @Test
    void theFirstRaceStartsOnTheJoinPlateau() {
        // The post-reset window must not delay the very first heat: nothing was reset.
        Harness harness = new Harness(60);
        harness.snapshot("race-1", "WAITING", 0, 0);
        assertEquals(1, harness.admin.starts);
    }

    @Test
    void aHoldBlocksTheStartUntilTheOperatorReleasesIt() {
        Harness harness = new Harness(60);
        harness.hold.hold();
        harness.snapshot("race-1", "WAITING", 0, 0);
        assertEquals(0, harness.admin.starts, "the director must not start while held");

        harness.hold.resume();
        harness.director.evaluate();
        assertEquals(1, harness.admin.starts, "the resume lets the start rule act again");
    }

    @Test
    void aResetOpensAWindowBeforeTheDirectorStartsAgain() {
        // The reset keeps the players registered, so the start policy is satisfied the
        // moment the new race appears; without the window the director restarts the heat
        // right under the operator's theme change.
        Harness harness = new Harness(60);
        harness.snapshot("race-1", "WAITING", 0, 0);
        harness.snapshot("race-1", "STARTED", 50, 50);
        harness.snapshot("race-1", "FINISHED", 100, 100);
        assertEquals(1, harness.admin.starts);

        harness.snapshot("race-2", "WAITING", 0, 0);
        harness.director.evaluate();
        assertEquals(1, harness.admin.starts, "the fresh race must wait out the window");
    }

    @Test
    void theWindowClosesAfterTheConfiguredSeconds() {
        Harness harness = new Harness(0);
        harness.snapshot("race-1", "WAITING", 0, 0);
        harness.snapshot("race-1", "STARTED", 50, 50);
        harness.snapshot("race-1", "FINISHED", 100, 100);
        harness.snapshot("race-2", "WAITING", 0, 0);
        assertEquals(2, harness.admin.starts, "a zero window is no window");
    }

    @Test
    void aFinishedHeatPutsAThemeOnTheConsole() {
        Harness harness = new Harness(0);
        harness.snapshot("race-1", "STARTED", 0, 0);
        harness.snapshot("race-1", "FINISHED", 100, 100);

        harness.runPendingDecisions();
        assertEquals(1, harness.proposals.pending().size(), "the next heat's look waits on the console");
    }

    @Test
    void aHoldBlocksTheNextHeatThemeProposal() {
        Harness harness = new Harness(0);
        harness.snapshot("race-1", "STARTED", 0, 0);
        harness.hold.hold();
        harness.snapshot("race-1", "FINISHED", 100, 100);

        harness.runPendingDecisions();
        assertTrue(harness.proposals.pending().isEmpty(), "no proposal while held");
    }

    @Test
    void aHoldSetWhileTheDecisionRunsDropsTheTheme() {
        Harness harness = new Harness(0);
        harness.snapshot("race-1", "STARTED", 0, 0);
        harness.snapshot("race-1", "FINISHED", 100, 100);
        assertFalse(harness.decisions.isEmpty(), "the theme decision was scheduled");

        harness.hold.hold();
        harness.runPendingDecisions();
        assertTrue(harness.proposals.pending().isEmpty(),
            "a decision that lands during a hold is dropped, not queued");
    }

    @Test
    void aBoostSituationReachesTheConsoleWhenTheDirectorIsFree() {
        Harness harness = new Harness(0);
        // Leader past a quarter of the track, trailing team 30 points behind: the deficit rule fires.
        harness.snapshot("race-1", "STARTED", 50, 20);

        harness.runPendingDecisions();
        assertEquals(1, harness.proposals.pending().size());
    }

    @Test
    void aHoldSetWhileTheDecisionRunsDropsTheBoost() {
        Harness harness = new Harness(0);
        harness.snapshot("race-1", "STARTED", 50, 20);
        assertFalse(harness.decisions.isEmpty(), "the boost decision was scheduled");

        harness.hold.hold();
        harness.runPendingDecisions();
        assertTrue(harness.proposals.pending().isEmpty(),
            "a decision that lands during a hold is dropped, not queued");
    }

    @Test
    void aHoldKeepsAQueuedLookQueuedUntilTheResume() {
        Harness harness = new Harness(0);
        harness.currentRace.update("race-1", "STARTED");
        harness.proposals.propose(Proposal.theme("race-1", "atlanta", "Aquarium for the next heat?").defer());
        harness.proposals.approve(harness.proposals.pending().get(0).proposal().id());
        assertTrue(harness.proposals.hasDeferred());

        harness.hold.hold();
        harness.snapshot("race-1", "STARTED", 0, 0);
        harness.snapshot("race-1", "FINISHED", 100, 100);
        harness.runPendingDecisions();
        assertNull(harness.admin.lastTheme, "a queued look must not apply while held");
        assertTrue(harness.proposals.hasDeferred());

        // The resume itself changes nothing on the game, so no snapshot arrives: the
        // evaluate timer has to carry the release.
        harness.hold.resume();
        harness.director.evaluate();
        harness.runPendingDecisions();
        assertEquals("atlanta", harness.admin.lastTheme);
        assertFalse(harness.proposals.hasDeferred());
    }
}
