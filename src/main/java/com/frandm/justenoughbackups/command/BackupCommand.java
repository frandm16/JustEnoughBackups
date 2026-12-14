package com.frandm.justenoughbackups.command;

import com.frandm.justenoughbackups.WorldBackupMod;
import com.frandm.justenoughbackups.backup.BackupMessages;
import com.frandm.justenoughbackups.backup.BackupPermissions;
import com.frandm.justenoughbackups.backup.BackupService;
import com.frandm.justenoughbackups.backup.model.BackupManifest;
import com.frandm.justenoughbackups.backup.model.BackupType;
import com.frandm.justenoughbackups.backup.storage.BackupStorage;
import com.frandm.justenoughbackups.config.BackupConfig;
import com.frandm.justenoughbackups.scheduler.BackupScheduler;
import com.frandm.justenoughbackups.scheduler.NextBackupStatus;
import com.frandm.justenoughbackups.text.ServerTranslations;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

public final class BackupCommand {
    private static final DateTimeFormatter NEXT_SCHEDULED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z", Locale.ROOT);

    private BackupCommand() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("jeb")
                        .requires(PermissionPredicates.custom(BackupPermissions::hasConfiguredPermission, false))
                        .then(Commands.literal("now")
                                .executes(context -> create(context.getSource(), BackupConfig.get().backupMode, ""))
                                .then(Commands.argument("name", StringArgument.greedyString())
                                        .executes(context -> create(context.getSource(), BackupConfig.get().backupMode, StringArgument.getString(context, "name")))))
                        .then(Commands.literal("create")
                                .then(Commands.literal("full")
                                        .executes(context -> create(context.getSource(), BackupType.FULL, ""))
                                        .then(Commands.argument("name", StringArgument.greedyString())
                                                .executes(context -> create(context.getSource(), BackupType.FULL, StringArgument.getString(context, "name")))))
                                .then(Commands.literal("partial")
                                        .executes(context -> create(context.getSource(), BackupType.PARTIAL, ""))
                                        .then(Commands.argument("name", StringArgument.greedyString())
                                                .executes(context -> create(context.getSource(), BackupType.PARTIAL, StringArgument.getString(context, "name")))))
                                .then(Commands.literal("differential")
                                        .executes(context -> create(context.getSource(), BackupType.DIFFERENTIAL, ""))
                                        .then(Commands.argument("name", StringArgument.greedyString())
                                                .executes(context -> create(context.getSource(), BackupType.DIFFERENTIAL, StringArgument.getString(context, "name"))))))
                        .then(Commands.literal("list")
                                .executes(context -> list(context.getSource())))
                        .then(Commands.literal("next")
                                .executes(context -> next(context.getSource())))
                        .then(Commands.literal("restore")
                                .then(Commands.argument("backup", StringArgument.greedyString())
                                        .suggests(SuggestionProviders.serverOnly((server, context, builder) -> suggestBackupNames(server, builder)))
                                        .executes(context -> restore(
                                                context.getSource(),
                                                StringArgument.getString(context, "backup")
                                        ))))
                        .then(Commands.literal("config")
                                .then(Commands.literal("reload")
                                        .executes(context -> reloadConfig(context.getSource()))))));
    }

    private static int create(CommandSourceStack source, BackupType type, String requestedName) {
        BackupService.createBackup(source.getServer(), type, "manual", requestedName)
                .thenAccept(manifest -> {
                })
                .exceptionally(exception -> {
                    WorldBackupMod.LOGGER.error("Manual backup failed.", exception);
                    return null;
                });

        return 1;
    }

    private static volatile List<String> cachedSuggestions = List.of();
    private static volatile long cachedSuggestionsAtNanos;

    private static int list(CommandSourceStack source) {
        net.minecraft.server.MinecraftServer server = source.getServer();
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                List<BackupManifest> backups = BackupService.listBackups(server);
                server.execute(() -> {
                    if (backups.isEmpty()) {
                        sendLocal(source, BackupMessages.withTitle(ServerTranslations.component("message.justenoughbackups.no_backups")));
                        return;
                    }
                    sendLocal(source, BackupMessages.withTitle(ServerTranslations.component("message.justenoughbackups.backup_count", String.valueOf(backups.size()))));
                    for (BackupManifest manifest : backups) {
                        sendLocal(source, formatBackup(manifest));
                    }
                });
            } catch (IOException exception) {
                WorldBackupMod.LOGGER.error("Failed to list backups.", exception);
                server.execute(() -> sendLocal(source, BackupMessages.withTitle(ServerTranslations.component("message.justenoughbackups.list_failed"))));
            }
        }, com.frandm.justenoughbackups.backup.parallel.BackupThreadPool.getExecutor());
        return 1;
    }

    private static int next(CommandSourceStack source) {
        List<NextBackupStatus> statuses = BackupScheduler.nextBackupStatus();

        if (statuses.isEmpty()) {
            sendLocal(source, BackupMessages.withTitle(ServerTranslations.component("message.justenoughbackups.next_disabled")));
            return 1;
        }
        for (NextBackupStatus status : statuses) {
            if (status.ready()) {
                sendLocal(source, BackupMessages.withTitle(ServerTranslations.component("message.justenoughbackups.next_ready")));
            } else if (status.isCronScheduled()) {
                sendLocal(source, BackupMessages.withTitle(ServerTranslations.component("message.justenoughbackups.next_waiting_scheduled",
                        status.type().commandName(),
                        formatDuration(status.remainingMillis()),
                        NEXT_SCHEDULED_FORMAT.format(status.scheduledAt()))));
            } else {
                sendLocal(source, BackupMessages.withTitle(ServerTranslations.component("message.justenoughbackups.next_waiting",
                        status.type().commandName(), formatDuration(status.remainingMillis()))));
            }
        }

        return 1;
    }

    private static int restore(CommandSourceStack source, String backupId) {
        BackupService.restoreBackupByName(source.getServer(), backupId)
                .thenAccept(restore -> source.getServer().execute(() -> {
                    source.getServer().halt(false);
                }))
                .exceptionally(exception -> {
                    WorldBackupMod.LOGGER.error("Restore failed.", exception);
                    return null;
                });
        return 1;
    }

    private static int reloadConfig(CommandSourceStack source) {
        BackupConfig config = BackupService.reloadConfig();
        BackupConfig.AutomaticSchedule schedule = config.automaticSchedule;
        String scheduleSummary = "full=" + describe(schedule.full)
                + ", differential=" + describe(schedule.differential)
                + ", partial=" + describe(schedule.partial);
        sendLocal(source, BackupMessages.withTitle(ServerTranslations.component("message.justenoughbackups.config_reloaded",
                String.valueOf(config.backupMode),
                String.valueOf(config.commandPermissionLevel),
                String.valueOf(config.messageChannel),
                scheduleSummary)));
        return 1;
    }

    private static String describe(BackupConfig.ScheduledBackup schedule) {
        String state = schedule.enabled ? "on" : "off";
        if (schedule.hasCron()) {
            String zoneSuffix = (schedule.timezone != null && !schedule.timezone.isBlank()) ? "@" + schedule.timezone : "";
            return state + "/cron(" + schedule.cron + zoneSuffix + ")";
        }
        return state + "/" + schedule.intervalMinutes + "m";
    }

    private static Component formatBackup(BackupManifest manifest) {
        String base = manifest.baseBackupId == null ? "none" : manifest.baseBackupId;
        int fileCount = manifest.includedFiles == null ? 0 : manifest.includedFiles.size();
        return BackupMessages.withTitle(ServerTranslations.component("message.justenoughbackups.backup_entry",
                manifest.id,
                manifest.type.commandName(),
                String.valueOf(fileCount),
                base,
                manifest.createdAt));
    }

    private static String formatDuration(long millis) {
        long totalSeconds = Math.max(0L, (millis + 999L) / 1000L);
        long days = totalSeconds / 86_400L;
        long hours = (totalSeconds % 86_400L) / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;

        if (days > 0L) {
            return days + "d " + hours + "h " + minutes + "m " + seconds + "s";
        }
        if (hours > 0L) {
            return hours + "h " + minutes + "m " + seconds + "s";
        }
        if (minutes > 0L) {
            return minutes + "m " + seconds + "s";
        }
        return seconds + "s";
    }

    private static void sendLocal(CommandSourceStack source, Component message) {
        if (source.getEntity() instanceof ServerPlayer player) {
            player.sendSystemMessage(message);
            return;
        }
        source.sendSuccess(() -> message, false);
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestBackupNames(
            MinecraftServer server,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder
    ) {
        long now = System.nanoTime();
        if (now - cachedSuggestionsAtNanos < 5_000_000_000L && !cachedSuggestions.isEmpty()) {
            return SuggestionContext.suggest(cachedSuggestions, builder);
        }
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                List<String> suggestions = BackupService.listBackups(server).stream()
                        .map(BackupStorage::displayName)
                        .filter(displayName -> !displayName.isBlank())
                        .toList();
                cachedSuggestions = suggestions;
                cachedSuggestionsAtNanos = System.nanoTime();
                return SuggestionContext.suggest(suggestions, builder).join();
            } catch (IOException exception) {
                WorldBackupMod.LOGGER.warn("Failed to suggest backups for restore command.", exception);
                return builder.build();
            }
        }, com.frandm.justenoughbackups.backup.parallel.BackupThreadPool.getExecutor());
    }
}
