package com.g4vrk.react.inference.service;

import com.g4vrk.functionalActions.parser.ActionParser;
import com.g4vrk.functionalActions.parser.impl.SimpleActionParser;
import com.g4vrk.functionalActions.registry.impl.SimpleActionRegistry;
import com.g4vrk.react.api.event.bus.Subscription;
import com.g4vrk.react.api.event.player.PlayerJoinEvent;
import com.g4vrk.react.api.extension.command.CommandRegistrar;
import com.g4vrk.react.api.extension.listener.ListenerRegistry;
import com.g4vrk.react.api.extension.service.ExtensionService;
import com.g4vrk.react.api.platform.PlatformServer;
import com.g4vrk.react.api.platform.player.PlatformPlayer;
import com.g4vrk.react.api.platform.sender.PlatformSender;
import com.g4vrk.react.api.rcp.environment.RCPEnvironment;
import com.g4vrk.react.api.rcp.meta.RCPMetadata;
import com.g4vrk.react.api.text.TextFormatter;
import com.g4vrk.react.inference.ReactInferenceRCP;
import com.g4vrk.react.inference.config.ActionsConfig;
import com.g4vrk.react.inference.config.ConnectionConfig;
import com.g4vrk.react.inference.config.FlowerConfig;
import com.g4vrk.react.inference.config.InferenceConfigRegistry;
import com.g4vrk.react.inference.config.VectorConfig;
import com.g4vrk.react.inference.link.Credential;
import com.g4vrk.react.inference.server.AccountClient;
import com.g4vrk.schedula.task.Task;
import com.g4vrk.schedula.task.TickSchedule;
import com.g4vrk.schedula.task.scheduler.TaskScheduler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.audience.MessageType;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.incendo.cloud.CommandManager;
import org.incendo.cloud.execution.ExecutionCoordinator;
import org.incendo.cloud.internal.CommandRegistrationHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.helpers.NOPLogger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies {@link ActivationReminder} banner scheduling, admin join prompts, command notices,
 * localization, lifecycle cancellation, and defensive null-proxy handling.
 */
final class ActivationReminderTest {

    private static final Pattern ALL_CAPS_WORD = Pattern.compile("\\b[A-ZА-ЯЁ]{2,}\\b");

    @Test
    void schedulesBannerAndPublishesEnglishNoticeWhenUnlinked() {

        final TestRig rig = new TestRig("en");
        final ActivationReminder reminder = new ActivationReminder(rig.environment);

        reminder.start(false);

        assertNotNull(rig.joinHandler.get());
        assertNotNull(rig.notice.get());
        final String noticeText = contentOf(rig.notice.get());
        assertTrue(noticeText.contains("Server not linked:"));
        assertTrue(noticeText.contains("run_command:'/react link'"));
        assertTrue(noticeText.contains("www.react-ac.space"));
        assertNoAllCaps(noticeText);

        assertEquals(2, rig.globalTasks.size());
        final ScheduledEntry startup = rig.globalTasks.get(0);
        final ScheduledEntry repeating = rig.globalTasks.get(1);
        assertEquals(TickSchedule.delayed(1L), startup.schedule);
        assertEquals(TickSchedule.repeating(72_000L, 72_000L), repeating.schedule);
        assertTrue(rig.consoleMessages.isEmpty());

        startup.run();
        assertEquals(7, rig.consoleMessages.size());
        assertTrue(rig.consoleMessages.get(1).contains("Server not linked"));
        assertTrue(rig.consoleMessages.get(1).contains("protection paused"));
        assertTrue(rig.consoleMessages.get(2).contains("4 free credits"));
        assertTrue(rig.consoleMessages.get(4).contains("/react link"));
        assertTrue(rig.consoleMessages.get(5).contains("https://www.react-ac.space"));
        for (final String line : rig.consoleMessages) {
            assertNoAllCaps(line);
        }

        rig.consoleMessages.clear();
        repeating.run();
        assertEquals(7, rig.consoleMessages.size());

        reminder.updateLinked(true);
        assertTrue(repeating.cancelled.get());
        assertNull(rig.notice.get());

        rig.consoleMessages.clear();
        repeating.run();
        assertTrue(rig.consoleMessages.isEmpty());

    }

    @Test
    void cancelsPendingStartupAndRepeatingTasksWhenLinkedBeforeStartupBannerRuns() {

        final TestRig rig = new TestRig("en");
        final ActivationReminder reminder = new ActivationReminder(rig.environment);

        reminder.start(false);
        assertEquals(2, rig.globalTasks.size());
        final ScheduledEntry startup = rig.globalTasks.get(0);
        final ScheduledEntry repeating = rig.globalTasks.get(1);

        reminder.updateLinked(true);
        assertTrue(startup.cancelled.get());
        assertTrue(repeating.cancelled.get());
        assertNull(rig.notice.get());

        startup.run();
        repeating.run();
        assertTrue(rig.consoleMessages.isEmpty());

        reminder.updateLinked(false);
        assertEquals(3, rig.globalTasks.size());
        assertEquals(TickSchedule.repeating(72_000L, 72_000L), rig.globalTasks.get(2).schedule);
        assertNotNull(rig.notice.get());

    }

    @Test
    void skipsBannersAndNoticeWhenInitiallyLinked() {

        final TestRig rig = new TestRig("ru");
        final ActivationReminder reminder = new ActivationReminder(rig.environment);

        reminder.start(true);

        assertTrue(rig.globalTasks.isEmpty());
        assertTrue(rig.entityTasks.isEmpty());
        assertTrue(rig.consoleMessages.isEmpty());
        assertNull(rig.notice.get());

        final List<String> playerMessages = new ArrayList<>();
        final PlatformPlayer admin = player(
                UUID.randomUUID(),
                Set.of("react.command.link"),
                () -> true,
                playerMessages
        );
        rig.fireJoin(admin);
        assertTrue(rig.entityTasks.isEmpty());

    }

    @Test
    void promptsAdminAfterFortyTicksInRussianAndIgnoresNonAdminsAndOfflinePlayers() {

        final TestRig rig = new TestRig("ru");
        final ActivationReminder reminder = new ActivationReminder(rig.environment);

        reminder.start(false);

        final String noticeText = contentOf(rig.notice.get());
        assertTrue(noticeText.contains("Сервер не привязан:"));
        assertTrue(noticeText.contains("4 бесплатных кредита на www.react-ac.space"));
        assertNoAllCaps(noticeText);

        rig.globalTasks.get(0).run();
        assertEquals(7, rig.consoleMessages.size());
        assertTrue(rig.consoleMessages.get(1).contains("Сервер не привязан"));
        assertTrue(rig.consoleMessages.get(2).contains("4 бесплатных кредита"));
        assertTrue(rig.consoleMessages.get(4).contains("/react link"));
        assertTrue(rig.consoleMessages.get(5).contains("https://www.react-ac.space"));
        for (final String line : rig.consoleMessages) {
            assertNoAllCaps(line);
        }

        final List<String> nonAdminMessages = new ArrayList<>();
        final PlatformPlayer regularPlayer = player(
                UUID.randomUUID(),
                Set.of("react.other"),
                () -> true,
                nonAdminMessages
        );
        rig.fireJoin(regularPlayer);
        assertTrue(rig.entityTasks.isEmpty());

        final List<String> permissions = List.of(
                "react.command.link",
                "react.alerts",
                "react.command.usage",
                "react.notify.update"
        );
        for (final String permission : permissions) {
            final int before = rig.entityTasks.size();
            final List<String> adminMessages = new ArrayList<>();
            final PlatformPlayer admin = player(
                    UUID.randomUUID(),
                    Set.of(permission),
                    () -> true,
                    adminMessages
            );
            rig.fireJoin(admin);
            assertEquals(before + 1, rig.entityTasks.size());
            final ScheduledEntry entry = rig.entityTasks.get(before);
            assertEquals(TickSchedule.delayed(40L), entry.schedule);
            assertTrue(adminMessages.isEmpty());

            entry.run();
            assertEquals(6, adminMessages.size());
            assertTrue(adminMessages.get(1).contains("Сервер не привязан"));
            assertTrue(adminMessages.get(4).contains("run_command:'/react link'"));
            assertTrue(adminMessages.get(4).contains("www.react-ac.space"));
            for (final String message : adminMessages) {
                assertNoAllCaps(message);
            }
        }
        assertEquals(4, rig.sounds.size());
        assertEquals("entity.experience_orb.pickup;0.7;1.2", rig.sounds.get(0));

        final AtomicBoolean online = new AtomicBoolean(true);
        final List<String> offlineMessages = new ArrayList<>();
        final PlatformPlayer disconnectingAdmin = player(
                UUID.randomUUID(),
                Set.of("react.alerts"),
                online::get,
                offlineMessages
        );
        rig.fireJoin(disconnectingAdmin);
        online.set(false);
        rig.entityTasks.get(rig.entityTasks.size() - 1).run();
        assertTrue(offlineMessages.isEmpty());

        final Set<String> temporaryPermissions = new HashSet<>(Set.of("react.alerts"));
        final List<String> revokedMessages = new ArrayList<>();
        rig.fireJoin(player(UUID.randomUUID(), temporaryPermissions, () -> true, revokedMessages));
        temporaryPermissions.clear();
        rig.entityTasks.get(rig.entityTasks.size() - 1).run();
        assertTrue(revokedMessages.isEmpty());

        final List<String> linkedBeforeDelayMessages = new ArrayList<>();
        final PlatformPlayer lateAdmin = player(
                UUID.randomUUID(),
                Set.of("react.alerts"),
                () -> true,
                linkedBeforeDelayMessages
        );
        rig.fireJoin(lateAdmin);
        reminder.updateLinked(true);
        rig.entityTasks.get(rig.entityTasks.size() - 1).run();
        assertTrue(linkedBeforeDelayMessages.isEmpty());

    }

    @Test
    void fallsBackToEnglishWhenLanguageIsNullOrUnknownAndCleansUpOnShutdown() {

        final TestRig nullLanguageRig = new TestRig(null);
        final ActivationReminder nullLanguageReminder = new ActivationReminder(nullLanguageRig.environment);
        nullLanguageReminder.start(false);
        assertTrue(contentOf(nullLanguageRig.notice.get()).contains("Server not linked:"));

        final List<String> enAdminMessages = new ArrayList<>();
        final PlatformPlayer admin = player(
                UUID.randomUUID(),
                Set.of("react.command.link"),
                () -> true,
                enAdminMessages
        );
        nullLanguageRig.fireJoin(admin);
        nullLanguageRig.entityTasks.get(0).run();
        assertEquals(6, enAdminMessages.size());
        assertTrue(enAdminMessages.get(4).contains("Link for free ›"));
        assertTrue(enAdminMessages.get(4).contains("run_command:'/react link'"));
        assertTrue(enAdminMessages.get(4).contains("www.react-ac.space"));

        nullLanguageReminder.shutdown();
        assertTrue(nullLanguageRig.unsubscribed.get());
        assertTrue(nullLanguageRig.globalTasks.get(0).cancelled.get());
        assertTrue(nullLanguageRig.globalTasks.get(1).cancelled.get());
        assertNull(nullLanguageRig.notice.get());

        final int entityTasksBefore = nullLanguageRig.entityTasks.size();
        nullLanguageRig.fireJoin(admin);
        assertEquals(entityTasksBefore, nullLanguageRig.entityTasks.size());

        final TestRig frenchRig = new TestRig("fr");
        final ActivationReminder frenchReminder = new ActivationReminder(frenchRig.environment);
        frenchReminder.start(false);
        assertTrue(contentOf(frenchRig.notice.get()).contains("Server not linked:"));
        frenchReminder.shutdown();

    }

    @Test
    void handlesMinimalNullProxiesAndConnectionServiceLinkStateCallback(
            final @TempDir Path dir
    ) throws Exception {

        final RCPEnvironment minimalEnvironment = (RCPEnvironment) Proxy.newProxyInstance(
                RCPEnvironment.class.getClassLoader(),
                new Class<?>[] {RCPEnvironment.class},
                (proxy, method, args) -> null
        );
        final ActivationReminder minimalReminder = new ActivationReminder(minimalEnvironment);
        minimalReminder.start(false);
        minimalReminder.updateLinked(true);
        minimalReminder.shutdown();

        final TestRig rig = new TestRig("en");
        final PlatformServer platform = (PlatformServer) Proxy.newProxyInstance(
                PlatformServer.class.getClassLoader(),
                new Class<?>[] {PlatformServer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "serverFingerprint" -> "fp";
                    case "dataDirectory" -> dir;
                    case "pluginVersion" -> "2.0.0";
                    case "language" -> "en";
                    case "console" -> rig.consoleAudience;
                    case "originToken" -> "origin_test_token_1234";
                    default -> null;
                }
        );
        final RCPMetadata metadata = new RCPMetadata(
                "React",
                "1.0.0",
                "com.g4vrk.react.inference.ReactInferenceRCP",
                2,
                null
        );
        final RCPEnvironment environment = (RCPEnvironment) Proxy.newProxyInstance(
                RCPEnvironment.class.getClassLoader(),
                new Class<?>[] {RCPEnvironment.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "directory" -> dir;
                    case "logger" -> NOPLogger.NOP_LOGGER;
                    case "platform" -> platform;
                    case "scheduler" -> rig.scheduler;
                    case "metadata" -> metadata;
                    case "listeners" -> rig.listeners;
                    case "text" -> rig.textFormatter;
                    case "actions" -> rig.actionParser;
                    case "commandNotice" -> {
                        rig.notice.set((Component) args[0]);
                        yield null;
                    }
                    default -> null;
                }
        );
        final InferenceConfigRegistry configs = new InferenceConfigRegistry(
                new ConnectionConfig(new ConnectionConfig.TimeoutConfig(Duration.ofSeconds(1), Duration.ofSeconds(5)), true, true),
                new FlowerConfig(1),
                new VectorConfig(64L),
                new ActionsConfig(
                        new ActionsConfig.Link(List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                        new ActionsConfig.TextSet(
                                "nl",
                                "un",
                                "en",
                                "dis",
                                ", ",
                                "-",
                                new ActionsConfig.ReasonSet("nl", "rep", "exp", "http")
                        )
                )
        );
        final ConnectionService connection = new ConnectionService(environment, configs);
        final ActivationReminder reminder = new ActivationReminder(environment);
        connection.onLinkStateChanged(reminder::updateLinked);
        reminder.start(connection.server().isLinked());
        assertNotNull(rig.notice.get());

        final AtomicBoolean callbackInvoked = new AtomicBoolean();
        connection.onLinkStateChanged(linked -> {
            callbackInvoked.set(!linked);
            reminder.updateLinked(linked);
        });
        connection.reload(configs);
        assertTrue(callbackInvoked.get());
        assertFalse(connection.server().isLinked());

        reminder.shutdown();
        connection.shutdown();

    }

    @Test
    void formatsRussianAndEnglishPromptsWithRealTextSerializerAndClickEvents() {

        for (final String language : List.of("en", "ru")) {
            final TestRig rig = new TestRig(language, true);
            final ActivationReminder reminder = new ActivationReminder(rig.environment);
            reminder.start(false);

            final Component notice = rig.notice.get();
            assertNotNull(notice);
            final String plainNotice = plainText(notice);
            assertFalse(plainNotice.contains("<gradient"));
            assertFalse(plainNotice.contains("<click"));
            assertFalse(plainNotice.contains("<gray>"));
            assertTrue(plainNotice.contains("/react link"));
            assertTrue(plainNotice.contains("www.react-ac.space"));
            assertNoAllCaps(plainNotice);
            assertTrue(hasClickEvent(notice, ClickEvent.Action.RUN_COMMAND, "/react link"));
            assertTrue(hasHoverEvent(notice));

            rig.globalTasks.get(0).run();
            assertEquals(7, rig.consoleComponents.size());
            for (final Component line : rig.consoleComponents) {
                final String plainLine = plainText(line);
                assertFalse(plainLine.contains("<gradient"));
                assertFalse(plainLine.contains("<#ff3655>"));
                assertFalse(plainLine.contains("<gray>"));
                assertNoAllCaps(plainLine);
            }

            final List<Component> playerComponents = new ArrayList<>();
            final PlatformPlayer admin = componentPlayer(
                    UUID.randomUUID(),
                    Set.of("react.command.link"),
                    playerComponents
            );
            rig.fireJoin(admin);
            rig.entityTasks.get(0).run();
            assertEquals(6, playerComponents.size());
            assertEquals(List.of("entity.experience_orb.pickup;0.7;1.2"), rig.sounds);

            boolean foundRunCommand = false;
            boolean foundOpenUrl = false;
            boolean foundHover = false;
            for (final Component message : playerComponents) {
                final String plainMessage = plainText(message);
                assertFalse(plainMessage.contains("[msg]"));
                assertFalse(plainMessage.contains("<gradient"));
                assertFalse(plainMessage.contains("<click"));
                assertNoAllCaps(plainMessage);
                if (hasClickEvent(message, ClickEvent.Action.RUN_COMMAND, "/react link")) {
                    foundRunCommand = true;
                }
                if (hasClickEvent(message, ClickEvent.Action.OPEN_URL, "https://www.react-ac.space")) {
                    foundOpenUrl = true;
                }
                if (hasHoverEvent(message)) {
                    foundHover = true;
                }
            }
            assertTrue(foundRunCommand);
            assertTrue(foundOpenUrl);
            assertTrue(foundHover);

            reminder.shutdown();
        }

    }

    @Test
    void connectionServiceLinkTransitionCancelsRemindersAndClearsNotice(
            final @TempDir Path dir
    ) throws Exception {

        final TestRig rig = new TestRig("en");
        final PlatformServer platform = (PlatformServer) Proxy.newProxyInstance(
                PlatformServer.class.getClassLoader(),
                new Class<?>[] {PlatformServer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "serverFingerprint" -> "fp-link";
                    case "dataDirectory" -> dir;
                    case "pluginVersion" -> "2.0.0";
                    case "language" -> "en";
                    case "console" -> rig.consoleAudience;
                    case "originToken" -> "origin_test_token_1234";
                    default -> null;
                }
        );
        final RCPMetadata metadata = new RCPMetadata(
                "React",
                "1.0.0",
                "com.g4vrk.react.inference.ReactInferenceRCP",
                2,
                null
        );
        final RCPEnvironment environment = (RCPEnvironment) Proxy.newProxyInstance(
                RCPEnvironment.class.getClassLoader(),
                new Class<?>[] {RCPEnvironment.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "directory" -> dir;
                    case "logger" -> NOPLogger.NOP_LOGGER;
                    case "platform" -> platform;
                    case "scheduler" -> rig.scheduler;
                    case "metadata" -> metadata;
                    case "listeners" -> rig.listeners;
                    case "text" -> rig.textFormatter;
                    case "actions" -> rig.actionParser;
                    case "commandNotice" -> {
                        rig.notice.set((Component) args[0]);
                        yield null;
                    }
                    default -> null;
                }
        );
        final InferenceConfigRegistry configs = testConfigs();
        final ConnectionService connection = new ConnectionService(environment, configs);
        final ActivationReminder reminder = new ActivationReminder(environment);
        connection.onLinkStateChanged(reminder::updateLinked);
        reminder.start(connection.server().isLinked());

        assertFalse(connection.server().isLinked());
        assertNotNull(rig.notice.get());
        assertEquals(2, rig.globalTasks.size());

        connection.link(
                connection.server(),
                new AccountClient.ConnectResult(Credential.unsigned("rx_linked"), "TestSrv", Map.of(), "", 0L)
        );
        assertTrue(connection.server().isLinked());
        assertNull(rig.notice.get());
        assertTrue(rig.globalTasks.get(0).cancelled.get());
        assertTrue(rig.globalTasks.get(1).cancelled.get());

        Files.deleteIfExists(dir.resolve(".link"));
        connection.reload(configs);
        assertFalse(connection.server().isLinked());
        assertNotNull(rig.notice.get());
        final long repeatingCount = rig.globalTasks.stream()
                .filter(entry -> TickSchedule.repeating(72_000L, 72_000L).equals(entry.schedule))
                .count();
        assertEquals(2L, repeatingCount);

        reminder.shutdown();
        connection.shutdown();

    }

    @Test
    void reactInferenceRcpLifecycleStartsUpdatesOnReloadAndShutsDownReminder(
            final @TempDir Path dir
    ) throws Exception {

        final TestRig rig = new TestRig("ru", true);
        final CommandManager<PlatformSender> commandManager = new CommandManager<PlatformSender>(
                ExecutionCoordinator.simpleCoordinator(),
                CommandRegistrationHandler.nullCommandRegistrationHandler()
        ) {

            @Override
            public boolean hasPermission(
                    final @NotNull PlatformSender sender,
                    final @NotNull String permission
            ) {

                return true;

            }

        };
        final CommandRegistrar commands = (CommandRegistrar) Proxy.newProxyInstance(
                CommandRegistrar.class.getClassLoader(),
                new Class<?>[] {CommandRegistrar.class},
                (proxy, method, args) -> {
                    if ("command".equals(method.getName()) && args != null && args.length >= 1) {
                        return commandManager.commandBuilder((String) args[0]);
                    }
                    return null;
                }
        );
        final ExtensionService services = (ExtensionService) Proxy.newProxyInstance(
                ExtensionService.class.getClassLoader(),
                new Class<?>[] {ExtensionService.class},
                (proxy, method, args) -> null
        );
        final PlatformServer platform = (PlatformServer) Proxy.newProxyInstance(
                PlatformServer.class.getClassLoader(),
                new Class<?>[] {PlatformServer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "serverFingerprint" -> "fp-rcp";
                    case "dataDirectory" -> dir;
                    case "pluginVersion" -> "2.0.0";
                    case "language" -> "ru";
                    case "console" -> rig.consoleAudience;
                    case "originToken" -> "origin_rcp_token_1234";
                    default -> null;
                }
        );
        final RCPMetadata metadata = new RCPMetadata(
                "React",
                "1.0.0",
                "com.g4vrk.react.inference.ReactInferenceRCP",
                2,
                null
        );
        final RCPEnvironment environment = (RCPEnvironment) Proxy.newProxyInstance(
                RCPEnvironment.class.getClassLoader(),
                new Class<?>[] {RCPEnvironment.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "directory" -> dir;
                    case "logger" -> NOPLogger.NOP_LOGGER;
                    case "platform" -> platform;
                    case "scheduler" -> rig.scheduler;
                    case "metadata" -> metadata;
                    case "listeners" -> rig.listeners;
                    case "text" -> rig.textFormatter;
                    case "actions" -> rig.actionParser;
                    case "commands" -> commands;
                    case "services" -> services;
                    case "commandNotice" -> {
                        rig.notice.set((Component) args[0]);
                        yield null;
                    }
                    default -> null;
                }
        );

        final ReactInferenceRCP rcp = new ReactInferenceRCP(environment);
        rcp.onEnable();
        assertNotNull(rig.notice.get());
        assertTrue(plainText(rig.notice.get()).contains("Сервер не привязан:"));
        assertNotNull(rig.joinHandler.get());

        final List<Component> adminMessages = new ArrayList<>();
        final PlatformPlayer admin = componentPlayer(UUID.randomUUID(), Set.of("react.alerts"), adminMessages);
        rig.fireJoin(admin);
        assertEquals(1, rig.entityTasks.size());
        rig.entityTasks.get(0).run();
        assertEquals(6, adminMessages.size());

        rcp.onReload();
        assertNotNull(rig.notice.get());

        rcp.onDisable();
        assertNull(rig.notice.get());
        assertTrue(rig.unsubscribed.get());
        assertNull(ReactInferenceRCP.instance());

    }

    private static @NotNull InferenceConfigRegistry testConfigs() {

        return new InferenceConfigRegistry(
                new ConnectionConfig(new ConnectionConfig.TimeoutConfig(Duration.ofSeconds(1), Duration.ofSeconds(5)), true, true),
                new FlowerConfig(1),
                new VectorConfig(64L),
                new ActionsConfig(
                        new ActionsConfig.Link(List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                        new ActionsConfig.TextSet(
                                "nl",
                                "un",
                                "en",
                                "dis",
                                ", ",
                                "-",
                                new ActionsConfig.ReasonSet("nl", "rep", "exp", "http")
                        )
                )
        );

    }

    private static @NotNull PlatformPlayer componentPlayer(
            final @NotNull UUID uniqueId,
            final @NotNull Set<String> permissions,
            final @NotNull List<Component> messages
    ) {

        return (PlatformPlayer) Proxy.newProxyInstance(
                PlatformPlayer.class.getClassLoader(),
                new Class<?>[] {PlatformPlayer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "uniqueId" -> uniqueId;
                    case "name" -> "Admin";
                    case "entityId" -> 1;
                    case "online" -> true;
                    case "hasPermission" -> permissions.contains((String) args[0]);
                    case "isPlayer" -> true;
                    case "asPlayer" -> proxy;
                    case "handle" -> proxy;
                    case "sendMessage" -> {
                        for (final Object arg : args) {
                            if (arg instanceof final Component component) {
                                messages.add(component);
                            }
                        }
                        yield null;
                    }
                    default -> null;
                }
        );

    }

    private static @NotNull String plainText(final @NotNull Component root) {

        final StringBuilder builder = new StringBuilder();
        appendPlainText(root, builder);
        return builder.toString();

    }

    private static void appendPlainText(
            final @NotNull Component component,
            final @NotNull StringBuilder output
    ) {

        if (component instanceof final TextComponent textComponent) {
            output.append(textComponent.content());
        }
        for (final Component child : component.children()) {
            appendPlainText(child, output);
        }

    }

    private static boolean hasClickEvent(
            final @NotNull Component root,
            final @NotNull ClickEvent.Action action,
            final @NotNull String value
    ) {

        final ClickEvent event = root.style().clickEvent();
        if (event != null && event.action() == action && value.equals(event.value())) {
            return true;
        }
        for (final Component child : root.children()) {
            if (hasClickEvent(child, action, value)) {
                return true;
            }
        }
        return false;

    }

    private static boolean hasHoverEvent(final @NotNull Component root) {

        final HoverEvent<?> event = root.style().hoverEvent();
        if (event != null) {
            return true;
        }
        for (final Component child : root.children()) {
            if (hasHoverEvent(child)) {
                return true;
            }
        }
        return false;

    }

    private static void assertNoAllCaps(final @NotNull String text) {

        assertFalse(ALL_CAPS_WORD.matcher(text).find(), "Unexpected ALL-CAPS word in: " + text);

    }

    private static @NotNull String contentOf(final @Nullable Component component) {

        assertNotNull(component);
        return ((TextComponent) component).content();

    }

    private static @NotNull PlatformPlayer player(
            final @NotNull UUID uniqueId,
            final @NotNull Set<String> permissions,
            final @NotNull BooleanSupplier online,
            final @NotNull List<String> messages
    ) {

        return (PlatformPlayer) Proxy.newProxyInstance(
                PlatformPlayer.class.getClassLoader(),
                new Class<?>[] {PlatformPlayer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "uniqueId" -> uniqueId;
                    case "name" -> "Admin";
                    case "entityId" -> 1;
                    case "online" -> online.getAsBoolean();
                    case "hasPermission" -> permissions.contains((String) args[0]);
                    case "isPlayer" -> true;
                    case "asPlayer" -> proxy;
                    case "handle" -> proxy;
                    case "sendMessage" -> {
                        for (final Object arg : args) {
                            if (arg instanceof final Component component) {
                                messages.add(contentOf(component));
                            }
                        }
                        yield null;
                    }
                    default -> null;
                }
        );

    }

    private static final class ScheduledEntry {

        private final Runnable runnable;
        private final TickSchedule schedule;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final Task task;

        private ScheduledEntry(
                final @NotNull Runnable runnable,
                final @NotNull TickSchedule schedule
        ) {

            this.runnable = runnable;
            this.schedule = schedule;
            this.task = (Task) Proxy.newProxyInstance(
                    Task.class.getClassLoader(),
                    new Class<?>[] {Task.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "cancel" -> {
                            cancelled.set(true);
                            yield null;
                        }
                        case "isCancelled" -> cancelled.get();
                        case "sync" -> true;
                        default -> null;
                    }
            );

        }

        private void run() {

            if (!cancelled.get()) {
                runnable.run();
            }

        }

    }

    private static final class TestRig {

        private final List<String> consoleMessages = new ArrayList<>();
        private final List<Component> consoleComponents = new ArrayList<>();
        private final List<String> sounds = new ArrayList<>();
        private final List<ScheduledEntry> globalTasks = new ArrayList<>();
        private final List<ScheduledEntry> entityTasks = new ArrayList<>();
        private final AtomicReference<Component> notice = new AtomicReference<>();
        private final AtomicReference<Consumer<PlayerJoinEvent>> joinHandler = new AtomicReference<>();
        private final AtomicBoolean unsubscribed = new AtomicBoolean();
        private final Audience consoleAudience;
        private final TextFormatter textFormatter;
        private final ActionParser<Audience> actionParser;
        private final ListenerRegistry listeners;
        private final TaskScheduler<PlatformPlayer> scheduler;
        private final RCPEnvironment environment;

        private TestRig(final @Nullable String language) {

            this(language, false);

        }

        private TestRig(
                final @Nullable String language,
                final boolean useRealSerializer
        ) {

            this.consoleAudience = new Audience() {

                @Override
                public void sendMessage(
                        final @NotNull Identity source,
                        final @NotNull Component message,
                        final @NotNull MessageType type
                ) {

                    consoleComponents.add(message);
                    consoleMessages.add(plainText(message));

                }

            };
            this.textFormatter = (TextFormatter) Proxy.newProxyInstance(
                    TextFormatter.class.getClassLoader(),
                    new Class<?>[] {TextFormatter.class},
                    (proxy, method, args) -> {
                        if ("format".equals(method.getName()) && args.length >= 1 && args[0] instanceof final String raw) {
                            return formatRaw(raw, useRealSerializer);
                        }
                        return Component.empty();
                    }
            );
            final SimpleActionRegistry<Audience> registry = new SimpleActionRegistry<>();
            registry.register(
                    (audience, args) -> audience.sendMessage(
                            useRealSerializer && (args == null || args.isBlank())
                                    ? Component.empty()
                                    : formatRaw(args == null ? "" : args, useRealSerializer)
                    ),
                    "msg",
                    "message"
            );
            registry.register(
                    (audience, args) -> sounds.add(args == null ? "" : args),
                    "sound",
                    "play-sound"
            );
            this.actionParser = new SimpleActionParser<>(registry);
            this.listeners = (ListenerRegistry) Proxy.newProxyInstance(
                    ListenerRegistry.class.getClassLoader(),
                    new Class<?>[] {ListenerRegistry.class},
                    (proxy, method, args) -> {
                        if ("subscribe".equals(method.getName()) && args != null && args.length >= 2) {
                            final Object handler = args[args.length - 1];
                            if (PlayerJoinEvent.class.equals(args[0]) && handler instanceof final Consumer<?> consumer) {
                                @SuppressWarnings("unchecked")
                                final Consumer<PlayerJoinEvent> typed = (Consumer<PlayerJoinEvent>) consumer;
                                joinHandler.set(typed);
                                return (Subscription) () -> unsubscribed.set(true);
                            }
                        }
                        return null;
                    }
            );
            @SuppressWarnings("unchecked")
            final TaskScheduler<PlatformPlayer> createdScheduler = (TaskScheduler<PlatformPlayer>) Proxy.newProxyInstance(
                    TaskScheduler.class.getClassLoader(),
                    new Class<?>[] {TaskScheduler.class},
                    (proxy, method, args) -> {
                        if ("schedule".equals(method.getName()) && args != null && args.length == 2
                                && args[0] instanceof final Runnable runnable
                                && args[1] instanceof final TickSchedule schedule) {
                            final ScheduledEntry entry = new ScheduledEntry(runnable, schedule);
                            globalTasks.add(entry);
                            return entry.task;
                        }
                        if ("scheduleEntity".equals(method.getName()) && args != null && args.length == 3
                                && args[1] instanceof final Runnable runnable
                                && args[2] instanceof final TickSchedule schedule) {
                            final ScheduledEntry entry = new ScheduledEntry(runnable, schedule);
                            entityTasks.add(entry);
                            return entry.task;
                        }
                        return null;
                    }
            );
            this.scheduler = createdScheduler;
            final PlatformServer platform = (PlatformServer) Proxy.newProxyInstance(
                    PlatformServer.class.getClassLoader(),
                    new Class<?>[] {PlatformServer.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "language" -> language;
                        case "console" -> consoleAudience;
                        default -> null;
                    }
            );
            this.environment = (RCPEnvironment) Proxy.newProxyInstance(
                    RCPEnvironment.class.getClassLoader(),
                    new Class<?>[] {RCPEnvironment.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "platform" -> platform;
                        case "text" -> textFormatter;
                        case "actions" -> actionParser;
                        case "listeners" -> listeners;
                        case "scheduler" -> scheduler;
                        case "commandNotice" -> {
                            notice.set((Component) args[0]);
                            yield null;
                        }
                        default -> null;
                    }
            );

        }

        private void fireJoin(final @NotNull PlatformPlayer player) {

            final Consumer<PlayerJoinEvent> handler = joinHandler.get();
            if (handler != null) {
                handler.accept(new PlayerJoinEvent(player));
            }

        }

        private static @NotNull Component formatRaw(
                final @NotNull String raw,
                final boolean useRealSerializer
        ) {

            return useRealSerializer
                    ? MiniMessage.miniMessage().deserialize(raw)
                    : Component.text(raw);

        }

    }

}
