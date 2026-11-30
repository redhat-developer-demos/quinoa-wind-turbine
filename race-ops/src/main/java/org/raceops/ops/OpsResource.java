package org.raceops.ops;

import io.smallrye.mutiny.Multi;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.reactive.RestStreamElementType;
import org.raceops.director.DirectorHealth;
import org.raceops.director.DirectorHold;
import org.raceops.director.ProposalService;
import org.raceops.monitor.OpsBroadcaster;
import org.raceops.monitor.OpsUpdate;

import java.util.List;

/**
 * The ops surface: an SSE stream of what survives the event filter, the current state
 * for pages that just loaded, the hold switch, and the approval endpoints for the
 * director's proposals. The director console (item 4) and this app's own /ops page both
 * read from here.
 */
@ApplicationScoped
@Path("/api/ops")
public class OpsResource {

    private final OpsBroadcaster broadcaster;
    private final ProposalService proposals;
    private final DirectorHealth health;
    private final DirectorHold directorHold;

    @Inject
    public OpsResource(OpsBroadcaster broadcaster, ProposalService proposals, DirectorHealth health,
                       DirectorHold directorHold) {
        this.broadcaster = broadcaster;
        this.proposals = proposals;
        this.health = health;
        this.directorHold = directorHold;
    }

    /**
     * The whole console state: the race, the director's pending proposal with its
     * approve/dismiss decision, what was recently decided, the problem that currently
     * stops the director from acting on the game (null when there is none), and whether
     * the operator is holding the director.
     */
    public record OpsSnapshot(OpsState race, List<ProposalService.ProposalView> pending,
                              List<ProposalService.ProposalView> recentProposals, String problem,
                              boolean held, long heldSince) {
    }

    @GET
    @Path("stream")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.APPLICATION_JSON)
    public Multi<OpsUpdate> stream() {
        return broadcaster.updates();
    }

    @GET
    @Path("state")
    @Produces(MediaType.APPLICATION_JSON)
    public OpsSnapshot state() {
        return new OpsSnapshot(broadcaster.state(), proposals.pending(), proposals.recent(), health.problem(),
            directorHold.held(), directorHold.heldSince());
    }

    /**
     * Freezes every director action: no start, no proposal, no queued look. For the moment
     * in a demo where the stage has to hold still — the room is still joining, or a theme
     * is about to go on. Watching continues, and the operator's own decisions on a pending
     * card still run.
     */
    @POST
    @Path("hold")
    @Produces(MediaType.APPLICATION_JSON)
    public OpsSnapshot hold() {
        directorHold.hold();
        return state();
    }

    /**
     * Releases the hold. The next evaluate tick may start the race (when the join plateau
     * and the post-reset window allow it) and releases a look queued from the last heat.
     */
    @POST
    @Path("resume")
    @Produces(MediaType.APPLICATION_JSON)
    public OpsSnapshot resume() {
        directorHold.resume();
        return state();
    }

    @POST
    @Path("proposals/{id}/approve")
    @Produces(MediaType.APPLICATION_JSON)
    public ProposalService.ProposalView approve(String id) {
        return proposals.approve(id).orElseThrow(() -> new jakarta.ws.rs.NotFoundException("No proposal " + id));
    }

    @POST
    @Path("proposals/{id}/dismiss")
    @Produces(MediaType.APPLICATION_JSON)
    public ProposalService.ProposalView dismiss(String id) {
        return proposals.dismiss(id).orElseThrow(() -> new jakarta.ws.rs.NotFoundException("No proposal " + id));
    }
}
