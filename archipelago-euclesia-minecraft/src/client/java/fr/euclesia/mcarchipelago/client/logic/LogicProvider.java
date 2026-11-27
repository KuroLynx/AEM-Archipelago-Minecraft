package fr.euclesia.mcarchipelago.client.logic;

import net.minecraft.resources.Identifier;

/**
 * Answers, for a given Minecraft advancement, whether the matching Archipelago
 * location is currently in logic.
 *
 * <p>This is the seam between the advancement-screen rendering (Phase 1) and the
 * real reachability source (Phase 2). The rendering never computes logic itself;
 * it only asks a {@link LogicProvider}. Phase 2 swaps the implementation registered
 * in {@link LogicProviders} (e.g. a data-driven evaluator fed by the apworld, or a
 * data-storage subscription) without touching the renderer or the mixin.
 */
public interface LogicProvider {
    /**
     * @param advancementId the Minecraft advancement id (e.g. {@code minecraft:adventure/bullseye})
     * @return the reachability state for the matching location, never {@code null}
     */
    LogicState stateFor(Identifier advancementId);

    /**
     * For a {@link LogicState#COLLECTED} tile: the state it would have if its check were not done
     * ({@code IN_LOGIC}, {@code OUT_OF_LOGIC} or {@code GLITCHABLE}). Meaningless for other tiles.
     */
    default LogicState logicBehindCollected(Identifier advancementId) {
        return LogicState.UNKNOWN;
    }

    /**
     * Why a tile has its colour: the location's cheapest routes, best first (see {@link LogicExplain}).
     * {@code null} when there is nothing to explain (no location, or already checked).
     */
    default Explanation explain(Identifier advancementId) {
        return null;
    }

    /**
     * {@code inLogic}: the tile is green, so the best route is the one in use. {@code glitchRoutes}: a
     * yellow tile's glitch routes, best first (the path in use); empty for other tiles.
     */
    record Explanation(boolean inLogic, java.util.List<java.util.List<LogicExplain.Requirement>> routes,
                       java.util.List<java.util.List<LogicExplain.Requirement>> glitchRoutes) {}
}
