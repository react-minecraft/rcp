package com.g4vrk.react.inference.service;

import com.g4vrk.functionalActions.list.ExecutableActionList;
import com.g4vrk.functionalActions.parser.ActionParser;
import com.g4vrk.react.api.event.bus.Subscription;
import com.g4vrk.react.api.event.player.PlayerJoinEvent;
import com.g4vrk.react.api.extension.listener.ListenerRegistry;
import com.g4vrk.react.api.platform.PlatformServer;
import com.g4vrk.react.api.platform.player.PlatformPlayer;
import com.g4vrk.react.api.rcp.environment.RCPEnvironment;
import com.g4vrk.react.api.text.TextFormatter;
import com.g4vrk.schedula.task.Task;
import com.g4vrk.schedula.task.TickSchedule;
import com.g4vrk.schedula.task.scheduler.TaskScheduler;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Manages activation reminders for unlinked servers and clears them as soon as the server is
 * linked or the RCP shuts down.
 */
public final class ActivationReminder {

    private static final long STARTUP_BANNER_DELAY_TICKS = 1L;
    private static final long CONSOLE_BANNER_PERIOD_TICKS = 72_000L;
    private static final long JOIN_PROMPT_DELAY_TICKS = 40L;

    private static final List<String> CONSOLE_BANNER_RU = List.of(
            " ",
            " <b><gradient:#eb2544:#ff3655>⚡ ʀᴇᴀᴄᴛ</gradient></b> <white>Сервер не привязан</white> <gray>→</gray> <#ff3655>защита приостановлена</#ff3655>",
            " <gray>➥ Привяжите сервер и заберите <white>4 бесплатных кредита</white> <dark_gray>(400 000 проверок, без карты)</dark_gray>",
            " ",
            " <gray>•</gray> <white>Команда:</white> <#ff3655>/react link</#ff3655> <dark_gray>· настройка занимает 30 секунд</dark_gray>",
            " <gray>•</gray> <white>Сайт:</white> <white>https://www.react-ac.space</white>",
            " "
    );
    private static final List<String> CONSOLE_BANNER_EN = List.of(
            " ",
            " <b><gradient:#eb2544:#ff3655>⚡ ʀᴇᴀᴄᴛ</gradient></b> <white>Server not linked</white> <gray>→</gray> <#ff3655>protection paused</#ff3655>",
            " <gray>➥ Link this server to claim <white>4 free credits</white> <dark_gray>(400,000 checks, no card required)</dark_gray>",
            " ",
            " <gray>•</gray> <white>Command:</white> <#ff3655>/react link</#ff3655> <dark_gray>· setup takes 30 seconds</dark_gray>",
            " <gray>•</gray> <white>Website:</white> <white>https://www.react-ac.space</white>",
            " "
    );

    private static final List<String> JOIN_ACTIONS_RU = List.of(
            "[msg] ",
            "[msg]  <b><gradient:#eb2544:#ff3655>⚡ ʀᴇᴀᴄᴛ</gradient></b> <white>Сервер не привязан</white> <gray>→</gray> <#ff3655>защита приостановлена</#ff3655>",
            "[msg]  <gray>➥ Заберите <white>4 бесплатных кредита</white> <dark_gray>(400 000 проверок, без карты)</dark_gray>",
            "[msg] ",
            "[msg]   <gradient:#eb2544:#ff3655><click:run_command:'/react link'><hover:show_text:'<white>Нажмите, чтобы выполнить /react link'>Подключить бесплатно ›</hover></click></gradient> <gray>|</gray> <white><click:open_url:'https://www.react-ac.space'><hover:show_text:'<white>Открыть www.react-ac.space'><u>www.react-ac.space</u></hover></click></white>",
            "[msg] ",
            "[sound] entity.experience_orb.pickup;0.7;1.2"
    );
    private static final List<String> JOIN_ACTIONS_EN = List.of(
            "[msg] ",
            "[msg]  <b><gradient:#eb2544:#ff3655>⚡ ʀᴇᴀᴄᴛ</gradient></b> <white>Server not linked</white> <gray>→</gray> <#ff3655>protection paused</#ff3655>",
            "[msg]  <gray>➥ Claim <white>4 free credits</white> <dark_gray>(400,000 checks, no card required)</dark_gray>",
            "[msg] ",
            "[msg]   <gradient:#eb2544:#ff3655><click:run_command:'/react link'><hover:show_text:'<white>Click to run /react link'>Link for free ›</hover></click></gradient> <gray>|</gray> <white><click:open_url:'https://www.react-ac.space'><hover:show_text:'<white>Open www.react-ac.space'><u>www.react-ac.space</u></hover></click></white>",
            "[msg] ",
            "[sound] entity.experience_orb.pickup;0.7;1.2"
    );

    private static final String COMMAND_NOTICE_RU = " <gray>➥</gray> <white>Сервер не привязан:</white> <gradient:#eb2544:#ff3655><click:run_command:'/react link'><hover:show_text:'<white>Нажмите, чтобы выполнить /react link'><u>/react link</u></hover></click></gradient> <dark_gray>· 4 бесплатных кредита на www.react-ac.space</dark_gray>";
    private static final String COMMAND_NOTICE_EN = " <gray>➥</gray> <white>Server not linked:</white> <gradient:#eb2544:#ff3655><click:run_command:'/react link'><hover:show_text:'<white>Click to run /react link'><u>/react link</u></hover></click></gradient> <dark_gray>· 4 free credits at www.react-ac.space</dark_gray>";

    private final RCPEnvironment environment;
    private final @Nullable Audience console;
    private final @Nullable TextFormatter text;
    private final @Nullable ListenerRegistry listeners;
    private final @Nullable TaskScheduler<PlatformPlayer> scheduler;
    private final List<String> bannerLines;
    private final @Nullable ExecutableActionList<? super Audience> joinActions;
    private final @Nullable Component noticeComponent;

    private volatile boolean linked;
    private volatile boolean closed;
    private boolean startupAnnounced;
    private @Nullable Task startupTask;
    private @Nullable Task repeatingTask;
    private @Nullable Subscription joinSubscription;

    /**
     * Creates an activation reminder bound to the given RCP environment.
     *
     * @param environment the hosting RCP environment
     */
    public ActivationReminder(final @NotNull RCPEnvironment environment) {

        this.environment = Objects.requireNonNull(environment, "environment");
        final PlatformServer platform = environment.platform();
        final String language = platform != null ? platform.language() : null;
        final boolean russian = "ru".equalsIgnoreCase(language);

        this.console = platform != null ? platform.console() : null;
        this.text = environment.text();
        this.listeners = environment.listeners();
        this.scheduler = environment.scheduler();
        this.bannerLines = russian ? CONSOLE_BANNER_RU : CONSOLE_BANNER_EN;

        final ActionParser<Audience> actionParser = environment.actions();
        this.joinActions = actionParser != null
                ? actionParser.parseAll(russian ? JOIN_ACTIONS_RU : JOIN_ACTIONS_EN)
                : null;
        this.noticeComponent = text != null
                ? text.format(russian ? COMMAND_NOTICE_RU : COMMAND_NOTICE_EN)
                : null;

    }

    /**
     * Subscribes to player join events and applies the initial link state.
     *
     * @param linked whether the server is currently linked
     */
    public synchronized void start(final boolean linked) {

        if (closed) {
            return;
        }
        if (listeners != null && joinSubscription == null) {
            joinSubscription = listeners.subscribe(PlayerJoinEvent.class, this::onPlayerJoin);
        }
        updateLinked(linked);

    }

    /**
     * Updates whether the server is linked, scheduling or cancelling reminders accordingly.
     *
     * @param linked {@code true} when linked, {@code false} while unlinked
     */
    public synchronized void updateLinked(final boolean linked) {

        this.linked = linked;
        if (closed || linked) {
            cancelScheduledTasks();
            environment.commandNotice(null);
            return;
        }
        environment.commandNotice(noticeComponent);
        if (scheduler == null) {
            return;
        }
        if (!startupAnnounced) {
            startupAnnounced = true;
            startupTask = scheduler.schedule(
                    this::sendStartupBannerIfUnlinked,
                    TickSchedule.delayed(STARTUP_BANNER_DELAY_TICKS)
            );
        }
        if (repeatingTask == null) {
            repeatingTask = scheduler.schedule(
                    this::sendConsoleBannerIfUnlinked,
                    TickSchedule.repeating(CONSOLE_BANNER_PERIOD_TICKS, CONSOLE_BANNER_PERIOD_TICKS)
            );
        }

    }

    /**
     * Stops all scheduled reminders, clears the command notice, and removes the join listener.
     */
    public synchronized void shutdown() {

        closed = true;
        cancelScheduledTasks();
        if (joinSubscription != null) {
            joinSubscription.unsubscribe();
            joinSubscription = null;
        }
        environment.commandNotice(null);

    }

    private void onPlayerJoin(final @NotNull PlayerJoinEvent event) {

        if (closed || linked) {
            return;
        }
        final PlatformPlayer player = event.player();
        if (scheduler == null || joinActions == null || !isAdmin(player)) {
            return;
        }
        scheduler.scheduleEntity(
                player,
                () -> deliverJoinPrompt(player),
                TickSchedule.delayed(JOIN_PROMPT_DELAY_TICKS)
        );

    }

    private void deliverJoinPrompt(final @NotNull PlatformPlayer player) {

        if (!closed && !linked && player.online() && joinActions != null && isAdmin(player)) {
            joinActions.run(player);
        }

    }

    private void sendStartupBannerIfUnlinked() {

        synchronized (this) {
            startupTask = null;
            if (closed || linked) {
                return;
            }
        }
        sendConsoleBanner();

    }

    private void sendConsoleBannerIfUnlinked() {

        if (closed || linked) {
            return;
        }
        sendConsoleBanner();

    }

    private void sendConsoleBanner() {

        if (console == null || text == null || closed || linked) {
            return;
        }
        final int count = bannerLines.size();
        for (int i = 0; i < count; i++) {
            if (closed || linked) {
                return;
            }
            final Component formatted = text.format(bannerLines.get(i));
            if (formatted != null) {
                console.sendMessage(formatted);
            }
        }

    }

    private void cancelScheduledTasks() {

        if (startupTask != null) {
            startupTask.cancel();
            startupTask = null;
        }
        if (repeatingTask != null) {
            repeatingTask.cancel();
            repeatingTask = null;
        }

    }

    private static boolean isAdmin(final @NotNull PlatformPlayer player) {

        return player.hasPermission("react.command.link")
                || player.hasPermission("react.alerts")
                || player.hasPermission("react.command.usage")
                || player.hasPermission("react.notify.update");

    }

}
