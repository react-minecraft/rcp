package com.g4vrk.react.inference.model.vector;

import com.g4vrk.react.api.rcp.environment.RCPEnvironment;
import com.g4vrk.react.api.rcp.player.RCPPlayer;
import com.g4vrk.react.inference.http.model.InferencePayload;
import com.g4vrk.react.inference.model.AimModel;
import com.g4vrk.react.inference.model.ModelAnswer;
import com.g4vrk.react.inference.model.ModelId;
import com.g4vrk.react.inference.model.RequestDispatcher;
import com.g4vrk.react.inference.model.vector.model.AimFrame;
import com.g4vrk.react.inference.model.vector.protocol.FrameCodec;
import com.g4vrk.react.inference.model.vector.service.AimStreamService;
import com.g4vrk.react.inference.model.vector.session.AimSession;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Vector Preview: aim frames collected from platform callbacks during combat, sent as FlatBuffers
 * ({@code protocol/vector}).
 */
public final class VectorModel implements AimModel {

    private static final ModelId ID = ModelId.VECTOR_PREVIEW;
    private static final Map<String, String> HEADERS = Map.of("X-Batch", "1");

    private final RequestDispatcher dispatcher;
    private final AimStreamService stream;

    /**
     * @param environment RCP environment
     * @param dispatcher  request dispatcher
     * @param combatTicks how many ticks a player counts as fighting after an attack, from {@code models/vector.yml}
     */
    public VectorModel(
            final @NotNull RCPEnvironment environment,
            final @NotNull RequestDispatcher dispatcher,
            final long combatTicks
    ) {

        this.dispatcher = dispatcher;
        this.stream = new AimStreamService(environment, dispatcher, combatTicks, this::onFrame, true);

    }

    public void combatTicks(final long combatTicks) {

        stream.combatTicks(combatTicks);

    }

    @Override
    public @NotNull ModelId id() {

        return ID;

    }

    /**
     * The frame stream, for addons that read Vector Preview frames.
     */
    public @NotNull AimStreamService stream() {

        return stream;

    }

    @Override
    public void onAttack(
            final @NotNull RCPPlayer player,
            final int targetEntityId
    ) {

        stream.onAttack(player, targetEntityId);

    }

    @Override
    public void onRotation(
            final @NotNull RCPPlayer player,
            final float @NotNull [] sample
    ) {

        if (player.inCombat() && (stream.observed() || dispatcher.acceptsFrames(player, ID))) {
            stream.onRotation(player, sample);
        }

    }

    private void onFrame(
            final @NotNull RCPPlayer player,
            final @NotNull AimSession session
    ) {

        if (!session.combatActivity.isActive()) {
            return;
        }
        session.resize(ID.window());
        final RequestDispatcher.Claim claim = dispatcher.tryStart(player, ID);
        if (claim == null) {
            return;
        }
        final AimFrame[] snapshot = session.pollSnapshot(ID.step());
        if (snapshot == null) {
            dispatcher.cancel(claim);
            return;
        }
        final String name = player.name();
        dispatcher.send(
                player,
                this,
                claim,
                token -> new InferencePayload(
                        FrameCodec.encodeBatch(snapshot, name, token),
                        HEADERS
                )
        );

    }

    @Override
    public @NotNull ModelAnswer readResponse(final byte @NotNull [] body) {

        final FrameCodec.Prediction prediction = FrameCodec.decodePrediction(body);
        return new ModelAnswer(
                prediction.probability(),
                prediction.threshold(),
                prediction.enforcementEnabled(),
                prediction.runId()
        );

    }

    @Override
    public void clearHistory(final @NotNull UUID player) {

        final AimSession session = stream.findPlayerData(player);
        if (session != null) {
            session.clearHistory();
        }

    }

    @Override
    public void resetPlayer(final @NotNull UUID player) {

        final AimSession session = stream.findPlayerData(player);
        if (session != null) {
            session.reset();
        }

    }

    @Override
    public void removePlayer(final @NotNull UUID player) {

        stream.removePlayerData(player);

    }

    @Override
    public void shutdown() {

        stream.shutdown();

    }

}
