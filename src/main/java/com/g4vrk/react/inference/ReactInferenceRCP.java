package com.g4vrk.react.inference;

import com.g4vrk.functionalActions.parser.ActionParser;
import com.g4vrk.react.api.rcp.environment.RCPEnvironment;
import com.g4vrk.react.api.rcp.provider.RCPProvider;
import com.g4vrk.react.inference.api.InferenceAPI;
import com.g4vrk.react.inference.capture.CaptureService;
import com.g4vrk.react.inference.command.LinkCommand;
import com.g4vrk.react.inference.config.InferenceConfigRegistry;
import com.g4vrk.react.inference.heartbeat.HeartbeatService;
import com.g4vrk.react.inference.model.AimModelRegistry;
import com.g4vrk.react.inference.service.ActivationReminder;
import com.g4vrk.react.inference.service.ConnectionService;
import com.g4vrk.react.inference.service.ModelService;
import java.util.List;
import net.kyori.adventure.audience.Audience;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The React RCP: the Flower and Vector models and the link to www.react-ac.space.
 */
public final class ReactInferenceRCP extends RCPProvider {

    private static volatile @Nullable ReactInferenceRCP instance;

    private final RCPEnvironment environment;
    private final ActionParser<Audience> actionParser;

    private ConnectionService connection;
    private ModelService models;
    private ActivationReminder reminder;
    private HeartbeatService heartbeat;
    private LinkCommand linkCommand;
    private CaptureService capture;

    public ReactInferenceRCP(final @NotNull RCPEnvironment environment) {

        super(environment);
        this.environment = environment;
        this.actionParser = environment.actions();

    }

    /**
     * The running RCP, for addons that read the models.
     */
    public static @Nullable ReactInferenceRCP instance() {

        return instance;

    }

    public @NotNull AimModelRegistry models() {

        return models.models();

    }

    @Override
    public void onEnable() throws Exception {

        final InferenceConfigRegistry configs = InferenceConfigRegistry.load(environment.directory(), environment.logger());
        connection = new ConnectionService(environment, configs);
        models = new ModelService(environment, connection.server(), configs);
        connection.onReplaced(models::use);

        reminder = new ActivationReminder(environment);
        connection.onLinkStateChanged(reminder::updateLinked);

        linkCommand = new LinkCommand(
                connection::server,
                connection::link,
                environment.scheduler(),
                environment.logger()
        );
        linkCommand.reload(actionParser, configs.actions());
        linkCommand.register(environment.commands());

        heartbeat = new HeartbeatService(environment, connection::server);
        heartbeat.reload(configs.connection().heartbeat(), configs.connection().remoteUpdate());

        capture = new CaptureService(environment, connection::server);
        capture.reload(configs.capture());

        instance = this;
        connection.refreshStatus();
        reminder.start(connection.server().isLinked());
        final List<String> modelIds = models.models().all().stream().map(model -> model.id().identity()).toList();
        environment.services().register(InferenceAPI.class, () -> modelIds);

    }

    @Override
    public void onReload() throws Exception {

        final InferenceConfigRegistry configs = InferenceConfigRegistry.load(environment.directory(), environment.logger());
        models.reload(configs);
        linkCommand.reload(actionParser, configs.actions());
        connection.reload(configs);
        capture.reload(configs.capture());
        heartbeat.reload(configs.connection().heartbeat(), configs.connection().remoteUpdate());
        if (reminder != null) {
            reminder.updateLinked(connection.server().isLinked());
        }

    }

    @Override
    public void onDisable() {

        instance = null;
        if (capture != null) {
            capture.shutdown();
        }
        if (heartbeat != null) {
            heartbeat.shutdown();
        }
        if (reminder != null) {
            reminder.shutdown();
        }
        if (models != null) {
            models.shutdown();
        }
        if (connection != null) {
            connection.shutdown();
        }

    }

}
