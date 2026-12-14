package com.frandm.justenoughbackups.client.screen.config;

import com.frandm.justenoughbackups.backup.model.BackupIntegrityMode;
import com.frandm.justenoughbackups.backup.model.BackupType;
import com.frandm.justenoughbackups.backup.model.BackupCompressionMethod;
import com.frandm.justenoughbackups.backup.BackupMessageChannel;
import com.frandm.justenoughbackups.backup.storage.remote.RemoteProviderType;
import com.frandm.justenoughbackups.client.screen.preview.PopupPreviewScreen;
import com.frandm.justenoughbackups.client.ui.ScreenChrome;
import com.frandm.justenoughbackups.client.ui.popup.PopupPositioning;
import com.frandm.justenoughbackups.config.BackupConfig;
import com.frandm.justenoughbackups.config.ConfigColor;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

public final class JEBConfigScreen extends Screen {
    private static final int TAB_Y = 32;
    private static final int TAB_H = 20;
    private static final int ROW_H = 32;
    private static final int ROW_GAP = 6;
    private static final int ROW_INSET = 8;
    private static final int CONTROL_H = 20;
    private static final int SCROLL_GUTTER = 12;
    private static final int SCROLL_W = 4;
    private static final int MIN_THUMB_H = 18;
    private static final int LIST_BUTTON_W = 22;

    private static final int ROW_COLOR = 0x66181818;
    private static final int ROW_BAD_COLOR = 0x66AA2222;
    private static final int OUTLINE_BAD_COLOR = 0xFFFF5555;

    private final Screen parent;
    private final ConfigScreenState state;
    private final ConfigValidator validator = new ConfigValidator();
    private final List<ConfigRow> rows = new ArrayList<>();
    private List<ValidationError> validationErrors = List.of();
    private boolean draggingScrollbar;
    private int scrollbarDragOffset;
    private ConfigColorChannel draggingChannel;
    private EditBox activeTextInput;

    public JEBConfigScreen(Screen parent) {
        super(Component.translatable("screen.justenoughbackups.config.title"));
        this.parent = parent;
        this.state = new ConfigScreenState(BackupConfig.get().copy());
    }

    @Override
    protected void init() {
        rebuildWidgets();
    }

    @Override
    protected void rebuildWidgets() {
        clearWidgets();
        rebuildRows();
    }

    private void rebuildRows() {
        rows.clear();
        if (!visibleTabs().contains(state.selectedTab)) {
            state.selectedTab = visibleTabs().get(0);
        }
        PopupPositioning.applyRatios(font, state.working.popup, state.previewPayload(), width, height);
        buildRowsForTab(state.selectedTab);
        clampScroll();
        validationErrors = validateVisibleTabs();
        clampPreviewPosition();
    }

    private void buildRowsForTab(ConfigTab tab) {
        int y = 0;
        int baseContainerX = contentWidth() / 6;
        int indentX = 16;

        for (ConfigFieldSpec spec : ConfigFieldSpecs.forTab(tab)) {
            ConfigFieldId id = spec.id();
            if (!shouldShowRemoteProviderField(id)) continue;
            if (!shouldShowCompressionField(id)) continue;

            boolean isSubOption = isAutomaticBackupSubOption(id);
            int x = isSubOption ? baseContainerX + indentX : baseContainerX;
            int w = isSubOption ? (4 * contentWidth() / 6) - indentX : (4 * contentWidth() / 6);
            int controlsW = Math.min(w, Math.clamp(w / 2, 80, 240));

            y = switch (id.controlType()) {
                case BOOLEAN -> booleanRow(x, y, w, controlsW, id, booleanGetter(id), booleanSetter(id));
                case ENUM -> enumRow(x, y, w, controlsW, id);
                case INT -> intRow(x, y, w, controlsW, spec, intGetter(id), intSetter(id));
                case TEXT -> textRow(x, y, w, controlsW, spec, textGetter(id), textSetter(id));
                case COLOR -> colorRow(x, y, w, controlsW, id, colorTarget(id));
                case CHANNEL -> channelRow(x, y, w, controlsW, channelFor(id));
                case ACTION -> actionRow(x, y, w, controlsW, id);
                case SECTION_HEADER -> sectionHeaderRow(x, y, w, id);
            };
        }
    }

    private boolean shouldShowRemoteProviderField(ConfigFieldId id) {
        boolean s3Field = id == ConfigFieldId.REMOTE_S3_ENDPOINT
                || id == ConfigFieldId.REMOTE_S3_REGION
                || id == ConfigFieldId.REMOTE_S3_BUCKET
                || id == ConfigFieldId.REMOTE_S3_PREFIX
                || id == ConfigFieldId.REMOTE_S3_ACCESS_KEY
                || id == ConfigFieldId.REMOTE_S3_SECRET_KEY;
        boolean webDavField = id == ConfigFieldId.REMOTE_WEBDAV_URL
                || id == ConfigFieldId.REMOTE_WEBDAV_PREFIX
                || id == ConfigFieldId.REMOTE_WEBDAV_USERNAME
                || id == ConfigFieldId.REMOTE_WEBDAV_PASSWORD;
        return (!s3Field && !webDavField)
                || (s3Field && state.working.remoteStorage.provider == RemoteProviderType.S3)
                || (webDavField && state.working.remoteStorage.provider == RemoteProviderType.WEBDAV);
    }

    private boolean shouldShowCompressionField(ConfigFieldId id) {
        if (id == ConfigFieldId.DEFLATE_COMPRESSION_LEVEL) {
            return state.working.compressionMethod == BackupCompressionMethod.DEFLATED;
        }
        if (id == ConfigFieldId.ZSTD_COMPRESSION_LEVEL) {
            return state.working.compressionMethod == BackupCompressionMethod.ZSTANDARD;
        }
        return true;
    }

    private boolean isAutomaticBackupSubOption(ConfigFieldId id) {
        return id == ConfigFieldId.AUTOMATIC_FULL_ENABLED
                || id == ConfigFieldId.AUTOMATIC_FULL_INTERVAL_MINUTES
                || id == ConfigFieldId.AUTOMATIC_FULL_CRON
                || id == ConfigFieldId.AUTOMATIC_FULL_TIMEZONE
                || id == ConfigFieldId.AUTOMATIC_PARTIAL_ENABLED
                || id == ConfigFieldId.AUTOMATIC_PARTIAL_INTERVAL_MINUTES
                || id == ConfigFieldId.AUTOMATIC_PARTIAL_CRON
                || id == ConfigFieldId.AUTOMATIC_PARTIAL_TIMEZONE
                || id == ConfigFieldId.AUTOMATIC_DIFFERENTIAL_ENABLED
                || id == ConfigFieldId.AUTOMATIC_DIFFERENTIAL_INTERVAL_MINUTES
                || id == ConfigFieldId.AUTOMATIC_DIFFERENTIAL_CRON
                || id == ConfigFieldId.AUTOMATIC_DIFFERENTIAL_TIMEZONE;
    }

    private Supplier<Boolean> booleanGetter(ConfigFieldId fieldId) {
        return switch (fieldId) {
            case PAUSE_WITHOUT_PLAYERS -> () -> state.working.pauseAutomaticBackupsWithoutPlayers;
            case BACKUP_ON_START -> () -> state.working.backupOnServerStart;
            case BACKUP_ON_STOP -> () -> state.working.backupOnServerStop;
            case AUTOMATIC_BACKUP_WARNING -> () -> state.working.automaticBackupWarningEnabled;
            case AUTOMATIC_FULL_ENABLED -> () -> state.working.automaticSchedule.full.enabled;
            case AUTOMATIC_PARTIAL_ENABLED -> () -> state.working.automaticSchedule.partial.enabled;
            case AUTOMATIC_DIFFERENTIAL_ENABLED -> () -> state.working.automaticSchedule.differential.enabled;
            case INCLUDE_SUMMARY_FILE -> () -> state.working.includeSummaryFile;
            case EXCLUDE_SAFETY_BACKUPS_FROM_INCREMENTAL -> () -> state.working.excludeSafetyBackupsFromIncremental;
            case REMOTE_STORAGE_ENABLED -> () -> state.working.remoteStorage.enabled;
            case POPUP_ENABLED -> () -> state.working.popup.enabled;
            case POPUP_SHOW_TITLE -> () -> state.working.popup.showTitle;
            case POPUP_CENTER_TEXT -> () -> state.working.popup.centerText;
            case POPUP_SHOW_BORDER -> () -> state.working.popup.showBorder;
            default -> throw new IllegalArgumentException("Not a boolean field: " + fieldId);
        };
    }

    private Consumer<Boolean> booleanSetter(ConfigFieldId fieldId) {
        return switch (fieldId) {
            case PAUSE_WITHOUT_PLAYERS -> value -> state.working.pauseAutomaticBackupsWithoutPlayers = value;
            case BACKUP_ON_START -> value -> state.working.backupOnServerStart = value;
            case BACKUP_ON_STOP -> value -> state.working.backupOnServerStop = value;
            case AUTOMATIC_BACKUP_WARNING -> value -> state.working.automaticBackupWarningEnabled = value;
            case AUTOMATIC_FULL_ENABLED -> value -> state.working.automaticSchedule.full.enabled = value;
            case AUTOMATIC_PARTIAL_ENABLED -> value -> state.working.automaticSchedule.partial.enabled = value;
            case AUTOMATIC_DIFFERENTIAL_ENABLED -> value -> state.working.automaticSchedule.differential.enabled = value;
            case INCLUDE_SUMMARY_FILE -> value -> state.working.includeSummaryFile = value;
            case EXCLUDE_SAFETY_BACKUPS_FROM_INCREMENTAL ->  value -> state.working.excludeSafetyBackupsFromIncremental = value;
            case REMOTE_STORAGE_ENABLED -> value -> state.working.remoteStorage.enabled = value;
            case POPUP_ENABLED -> value -> state.working.popup.enabled = value;
            case POPUP_SHOW_TITLE -> value -> state.working.popup.showTitle = value;
            case POPUP_CENTER_TEXT -> value -> state.working.popup.centerText = value;
            case POPUP_SHOW_BORDER -> value -> state.working.popup.showBorder = value;
            default -> throw new IllegalArgumentException("Not a boolean field: " + fieldId);
        };
    }

    private IntSupplier intGetter(ConfigFieldId fieldId) {
        return switch (fieldId) {
            case INTERVAL_MINUTES -> () -> state.working.automaticIntervalMinutes;
            case AUTOMATIC_BACKUP_WARNING_MINUTES -> () -> state.working.automaticBackupWarningMinutes;
            case AUTOMATIC_FULL_INTERVAL_MINUTES -> () -> state.working.automaticSchedule.full.intervalMinutes;
            case AUTOMATIC_PARTIAL_INTERVAL_MINUTES -> () -> state.working.automaticSchedule.partial.intervalMinutes;
            case AUTOMATIC_DIFFERENTIAL_INTERVAL_MINUTES -> () -> state.working.automaticSchedule.differential.intervalMinutes;
            case STARTUP_FULL_MINIMUM_AGE -> () -> state.working.startupBackupThreshold.fullMinutes;
            case STARTUP_PARTIAL_MINIMUM_AGE -> () -> state.working.startupBackupThreshold.partialMinutes;
            case STARTUP_DIFFERENTIAL_MINIMUM_AGE -> () -> state.working.startupBackupThreshold.differentialMinutes;
            case KEEP_FULL -> () -> state.working.retention.full;
            case KEEP_PARTIAL -> () -> state.working.retention.incremental;
            case KEEP_DIFFERENTIAL -> () -> state.working.retention.differential;
            case MAX_TOTAL_SIZE_MB -> () -> state.working.retention.maxTotalSizeMb;
            case MINIMUM_FREE_SPACE_RESERVE_MB -> () -> state.working.minimumFreeSpaceReserveMb;
            case WATCHDOG_TIMEOUT_SECONDS -> () -> state.working.watchdogTimeoutSeconds;
            case THREAD_COUNT -> () -> state.working.threadCount;
            case DEFLATE_COMPRESSION_LEVEL -> () -> state.working.deflateCompressionLevel;
            case ZSTD_COMPRESSION_LEVEL -> () -> state.working.zstdCompressionLevel;
            case REMOTE_STORAGE_RETRIES -> () -> state.working.remoteStorage.maxRetries;
            case PERMISSION_LEVEL -> () -> state.working.commandPermissionLevel;
            default -> throw new IllegalArgumentException("Not an int field: " + fieldId);
        };
    }

    private IntConsumer intSetter(ConfigFieldId fieldId) {
        return switch (fieldId) {
            case INTERVAL_MINUTES -> value -> state.working.automaticIntervalMinutes = value;
            case AUTOMATIC_BACKUP_WARNING_MINUTES -> value -> state.working.automaticBackupWarningMinutes = value;
            case AUTOMATIC_FULL_INTERVAL_MINUTES -> value -> state.working.automaticSchedule.full.intervalMinutes = value;
            case AUTOMATIC_PARTIAL_INTERVAL_MINUTES -> value -> state.working.automaticSchedule.partial.intervalMinutes = value;
            case AUTOMATIC_DIFFERENTIAL_INTERVAL_MINUTES -> value -> state.working.automaticSchedule.differential.intervalMinutes = value;
            case STARTUP_FULL_MINIMUM_AGE -> value -> state.working.startupBackupThreshold.fullMinutes = value;
            case STARTUP_PARTIAL_MINIMUM_AGE -> value -> state.working.startupBackupThreshold.partialMinutes = value;
            case STARTUP_DIFFERENTIAL_MINIMUM_AGE -> value -> state.working.startupBackupThreshold.differentialMinutes = value;
            case KEEP_FULL -> value -> state.working.retention.full = value;
            case KEEP_PARTIAL -> value -> state.working.retention.incremental = value;
            case KEEP_DIFFERENTIAL -> value -> state.working.retention.differential = value;
            case MAX_TOTAL_SIZE_MB -> value -> state.working.retention.maxTotalSizeMb = value;
            case MINIMUM_FREE_SPACE_RESERVE_MB -> value -> state.working.minimumFreeSpaceReserveMb = value;
            case WATCHDOG_TIMEOUT_SECONDS -> value -> state.working.watchdogTimeoutSeconds = value;
            case THREAD_COUNT -> value -> state.working.threadCount = value;
            case DEFLATE_COMPRESSION_LEVEL -> value -> state.working.deflateCompressionLevel = value;
            case ZSTD_COMPRESSION_LEVEL -> value -> state.working.zstdCompressionLevel = value;
            case REMOTE_STORAGE_RETRIES -> value -> state.working.remoteStorage.maxRetries = value;
            case PERMISSION_LEVEL -> value -> state.working.commandPermissionLevel = value;
            default -> throw new IllegalArgumentException("Not an int field: " + fieldId);
        };
    }

    private Supplier<String> textGetter(ConfigFieldId fieldId) {
        return switch (fieldId) {
            case BACKUP_DIRECTORY -> () -> state.working.backupDirectory;
            case TEMP_DIRECTORY -> () -> state.working.tempBackupDirectory;
            case AUTOMATIC_FULL_CRON -> () -> state.working.automaticSchedule.full.cron;
            case AUTOMATIC_FULL_TIMEZONE -> () -> state.working.automaticSchedule.full.timezone;
            case AUTOMATIC_DIFFERENTIAL_CRON -> () -> state.working.automaticSchedule.differential.cron;
            case AUTOMATIC_DIFFERENTIAL_TIMEZONE -> () -> state.working.automaticSchedule.differential.timezone;
            case AUTOMATIC_PARTIAL_CRON -> () -> state.working.automaticSchedule.partial.cron;
            case AUTOMATIC_PARTIAL_TIMEZONE -> () -> state.working.automaticSchedule.partial.timezone;
            case REMOTE_S3_ENDPOINT -> () -> state.working.remoteStorage.s3Endpoint;
            case REMOTE_S3_REGION -> () -> state.working.remoteStorage.s3Region;
            case REMOTE_S3_BUCKET -> () -> state.working.remoteStorage.s3Bucket;
            case REMOTE_S3_PREFIX -> () -> state.working.remoteStorage.s3Prefix;
            case REMOTE_S3_ACCESS_KEY -> () -> state.working.remoteStorage.s3AccessKey;
            case REMOTE_S3_SECRET_KEY -> () -> state.working.remoteStorage.s3SecretKey;
            case REMOTE_WEBDAV_URL -> () -> state.working.remoteStorage.webDavUrl;
            case REMOTE_WEBDAV_PREFIX -> () -> state.working.remoteStorage.webDavPrefix;
            case REMOTE_WEBDAV_USERNAME -> () -> state.working.remoteStorage.webDavUsername;
            case REMOTE_WEBDAV_PASSWORD -> () -> state.working.remoteStorage.webDavPassword;
            case POPUP_TITLE -> () -> state.working.popup.title;
            case POPUP_RUNNING_TEXT -> () -> state.working.popup.runningText;
            case POPUP_SCANNING_TEXT -> () -> state.working.popup.scanningText;
            case POPUP_COMPLETED_TEXT -> () -> state.working.popup.completedText;
            case POPUP_FAILED_TEXT -> () -> state.working.popup.failedText;
            default -> throw new IllegalArgumentException("Not a text field: " + fieldId);
        };
    }

    private Consumer<String> textSetter(ConfigFieldId fieldId) {
        return switch (fieldId) {
            case BACKUP_DIRECTORY -> value -> state.working.backupDirectory = value;
            case TEMP_DIRECTORY -> value -> state.working.tempBackupDirectory = value;
            case AUTOMATIC_FULL_CRON -> value -> state.working.automaticSchedule.full.cron = value;
            case AUTOMATIC_FULL_TIMEZONE -> value -> state.working.automaticSchedule.full.timezone = value;
            case AUTOMATIC_DIFFERENTIAL_CRON -> value -> state.working.automaticSchedule.differential.cron = value;
            case AUTOMATIC_DIFFERENTIAL_TIMEZONE -> value -> state.working.automaticSchedule.differential.timezone = value;
            case AUTOMATIC_PARTIAL_CRON -> value -> state.working.automaticSchedule.partial.cron = value;
            case AUTOMATIC_PARTIAL_TIMEZONE -> value -> state.working.automaticSchedule.partial.timezone = value;
            case REMOTE_S3_ENDPOINT -> value -> state.working.remoteStorage.s3Endpoint = value;
            case REMOTE_S3_REGION -> value -> state.working.remoteStorage.s3Region = value;
            case REMOTE_S3_BUCKET -> value -> state.working.remoteStorage.s3Bucket = value;
            case REMOTE_S3_PREFIX -> value -> state.working.remoteStorage.s3Prefix = value;
            case REMOTE_S3_ACCESS_KEY -> value -> state.working.remoteStorage.s3AccessKey = value;
            case REMOTE_S3_SECRET_KEY -> value -> state.working.remoteStorage.s3SecretKey = value;
            case REMOTE_WEBDAV_URL -> value -> state.working.remoteStorage.webDavUrl = value;
            case REMOTE_WEBDAV_PREFIX -> value -> state.working.remoteStorage.webDavPrefix = value;
            case REMOTE_WEBDAV_USERNAME -> value -> state.working.remoteStorage.webDavUsername = value;
            case REMOTE_WEBDAV_PASSWORD -> value -> state.working.remoteStorage.webDavPassword = value;
            case POPUP_TITLE -> value -> state.working.popup.title = value;
            case POPUP_RUNNING_TEXT -> value -> state.working.popup.runningText = value;
            case POPUP_SCANNING_TEXT -> value -> state.working.popup.scanningText = value;
            case POPUP_COMPLETED_TEXT -> value -> state.working.popup.completedText = value;
            case POPUP_FAILED_TEXT -> value -> state.working.popup.failedText = value;
            default -> throw new IllegalArgumentException("Not a text field: " + fieldId);
        };
    }

    private ConfigColorTarget colorTarget(ConfigFieldId fieldId) {
        return switch (fieldId) {
            case POPUP_BACKGROUND_COLOR -> ConfigColorTarget.BACKGROUND;
            case POPUP_RUNNING_COLOR -> ConfigColorTarget.RUNNING;
            case POPUP_COMPLETED_COLOR -> ConfigColorTarget.COMPLETED;
            case POPUP_FAILED_COLOR -> ConfigColorTarget.FAILED;
            case POPUP_TEXT_COLOR -> ConfigColorTarget.TEXT;
            default -> throw new IllegalArgumentException("Not a color field: " + fieldId);
        };
    }

    private ConfigColorChannel channelFor(ConfigFieldId fieldId) {
        return switch (fieldId) {
            case POPUP_CHANNEL_A -> ConfigColorChannel.ALPHA;
            case POPUP_CHANNEL_R -> ConfigColorChannel.RED;
            case POPUP_CHANNEL_G -> ConfigColorChannel.GREEN;
            case POPUP_CHANNEL_B -> ConfigColorChannel.BLUE;
            default -> throw new IllegalArgumentException("Not a channel field: " + fieldId);
        };
    }

    private int booleanRow(int x, int y, int w, int controlsW, ConfigFieldId fieldId, Supplier<Boolean> getter, Consumer<Boolean> setter) {
        addRow(x, y, w, fieldId, (graphics, row, screenY, mouseX, mouseY) -> {
            Rect control = controlRect(row, screenY, controlsW);
            drawButton(graphics, control, toggleMessage(getter.get()), true, control.contains(mouseX, mouseY));
        }, (row, screenY, mouseX, mouseY) -> {
            Rect control = controlRect(row, screenY, controlsW);
            if (!control.contains(mouseX, mouseY)) {
                return false;
            }
            setter.accept(!getter.get());
            rebuildRows();
            return true;
        });
        return y + ROW_H + ROW_GAP;
    }

    private int enumRow(int x, int y, int w, int controlsW, ConfigFieldId fieldId) {
        return switch (fieldId) {
            case BACKUP_MODE -> enumRow(x, y, w, controlsW, fieldId, state.working.backupMode, BackupType.values(), value -> state.working.backupMode = value);
            case MESSAGE_CHANNEL -> enumRow(x, y, w, controlsW, fieldId, state.working.messageChannel, BackupMessageChannel.values(), value -> state.working.messageChannel = value);
            case INTEGRITY_MODE -> enumRow(x, y, w, controlsW, fieldId, state.working.integrityMode, BackupIntegrityMode.values(), value -> state.working.integrityMode = value);
            case COMPRESSION_METHOD -> enumRow(x, y, w, controlsW, fieldId, state.working.compressionMethod, BackupCompressionMethod.values(), value -> state.working.compressionMethod = value);
            case REMOTE_STORAGE_PROVIDER -> enumRow(x, y, w, controlsW, fieldId, state.working.remoteStorage.provider, RemoteProviderType.values(), value -> state.working.remoteStorage.provider = value);
            default -> throw new IllegalArgumentException("Unsupported enum field: " + fieldId);
        };
    }

    private <T extends Enum<T>> int enumRow(int x, int y, int w, int controlsW, ConfigFieldId fieldId, T selected, T[] values, Consumer<T> setter) {
        addRow(x, y, w, fieldId, (graphics, row, screenY, mouseX, mouseY) -> {
            Rect control = controlRect(row, screenY, controlsW);
            drawButton(graphics, control, Component.literal(selected.toString()), true, control.contains(mouseX, mouseY));
        }, (row, screenY, mouseX, mouseY) -> {
            Rect control = controlRect(row, screenY, controlsW);
            if (!control.contains(mouseX, mouseY)) {
                return false;
            }
            int next = (selected.ordinal() + 1) % values.length;
            setter.accept(values[next]);
            rebuildRows();
            return true;
        });
        return y + ROW_H + ROW_GAP;
    }

    private int intRow(int x, int y, int w, int controlsW, ConfigFieldSpec spec, IntSupplier getter, IntConsumer setter) {
        addRow(x, y, w, spec.id(), (graphics, row, screenY, mouseX, mouseY) -> {
            Rect control = controlRect(row, screenY, controlsW);
            Rect minus = new Rect(control.x, control.y, 22, CONTROL_H);
            Rect plus = new Rect(control.x + control.w - 22, control.y, 22, CONTROL_H);
            Rect field = new Rect(control.x + 26, control.y, control.w - 52, CONTROL_H);
            drawButton(graphics, minus, Component.translatable("screen.justenoughbackups.config.decrement"), true, minus.contains(mouseX, mouseY));
            drawField(graphics, field, spec.id(), state.rawInputs.getOrDefault(spec.id(), String.valueOf(getter.getAsInt())), mouseX, mouseY);
            drawButton(graphics, plus, Component.translatable("screen.justenoughbackups.config.increment"), true, plus.contains(mouseX, mouseY));
        }, (row, screenY, mouseX, mouseY) -> {
            Rect control = controlRect(row, screenY, controlsW);
            Rect minus = new Rect(control.x, control.y, 22, CONTROL_H);
            Rect plus = new Rect(control.x + control.w - 22, control.y, 22, CONTROL_H);
            Rect field = new Rect(control.x + 26, control.y, control.w - 52, CONTROL_H);
            if (minus.contains(mouseX, mouseY)) {
                int next = Math.clamp(getter.getAsInt() - 1, spec.min(), spec.max());
                setter.accept(next);
                state.rawInputs.put(spec.id(), String.valueOf(next));
                rebuildRows();
                return true;
            }
            if (plus.contains(mouseX, mouseY)) {
                int next = Math.clamp(getter.getAsInt() + 1, spec.min(), spec.max());
                setter.accept(next);
                state.rawInputs.put(spec.id(), String.valueOf(next));
                rebuildRows();
                return true;
            }
            if (field.contains(mouseX, mouseY)) {
                focusField(spec.id(), state.rawInputs.getOrDefault(spec.id(), String.valueOf(getter.getAsInt())));
                return true;
            }
            return false;
        });
        return y + ROW_H + ROW_GAP;
    }

    private int textRow(int x, int y, int w, int controlsW, ConfigFieldSpec spec, Supplier<String> getter, Consumer<String> setter) {
        addRow(x, y, w, spec.id(), (graphics, row, screenY, mouseX, mouseY) -> {
            Rect field = controlRect(row, screenY, controlsW);
            drawField(graphics, field, spec.id(), state.rawInputs.getOrDefault(spec.id(), value(getter.get())), mouseX, mouseY);
        }, (row, screenY, mouseX, mouseY) -> {
            Rect field = controlRect(row, screenY, controlsW);
            if (field.contains(mouseX, mouseY)) {
                focusField(spec.id(), state.rawInputs.getOrDefault(spec.id(), value(getter.get())));
                setter.accept(state.rawInputs.getOrDefault(spec.id(), value(getter.get())));
                return true;
            }
            return false;
        });
        return y + ROW_H + ROW_GAP;
    }

    private int colorRow(int x, int y, int w, int controlsW, ConfigFieldId fieldId, ConfigColorTarget target) {
        addRow(x, y, w, fieldId, (graphics, row, screenY, mouseX, mouseY) -> {
            Rect control = controlRect(row, screenY, controlsW);
            Rect edit = new Rect(control.x, control.y, Math.clamp(control.w / 3, 34, 52), CONTROL_H);
            Rect field = new Rect(edit.x + edit.w + 6, control.y, control.w - edit.w - 6, CONTROL_H);
            drawButton(graphics, edit, Component.translatable(target == state.selectedColor ? "screen.justenoughbackups.config.editing" : "screen.justenoughbackups.config.edit"), true, edit.contains(mouseX, mouseY));
            drawField(graphics, field, fieldId, state.rawInputs.getOrDefault(fieldId, target.get(state.working.popup)), mouseX, mouseY);
            int swatchX = row.x + Math.max(54, row.w / 2 - 42);
            graphics.fill(swatchX, screenY + 8, swatchX + 18, screenY + 26, 0xFF000000);
            graphics.fill(swatchX + 1, screenY + 9, swatchX + 17, screenY + 25, target.argb(state.working.popup));
            graphics.outline(swatchX, screenY + 8, 18, 18, target == state.selectedColor ? 0xFFFFFFFF : 0xFF555555);
        }, (row, screenY, mouseX, mouseY) -> {
            Rect control = controlRect(row, screenY, controlsW);
            Rect edit = new Rect(control.x, control.y, Math.clamp(control.w / 3, 34, 52), CONTROL_H);
            Rect field = new Rect(edit.x + edit.w + 6, control.y, control.w - edit.w - 6, CONTROL_H);
            if (edit.contains(mouseX, mouseY)) {
                state.selectedColor = target;
                return true;
            }
            if (field.contains(mouseX, mouseY)) {
                focusField(fieldId, state.rawInputs.getOrDefault(fieldId, target.get(state.working.popup)));
                state.selectedColor = target;
                return true;
            }
            return false;
        });
        return y + ROW_H + ROW_GAP;
    }

    private int channelRow(int x, int y, int w, int controlsW, ConfigColorChannel channel) {
        ConfigFieldId fieldId = switch (channel) {
            case ALPHA -> ConfigFieldId.POPUP_CHANNEL_A;
            case RED -> ConfigFieldId.POPUP_CHANNEL_R;
            case GREEN -> ConfigFieldId.POPUP_CHANNEL_G;
            case BLUE -> ConfigFieldId.POPUP_CHANNEL_B;
        };
        addRow(x, y, w, fieldId, (graphics, row, screenY, mouseX, mouseY) -> {
            Rect slider = controlRect(row, screenY, controlsW);
            drawSlider(graphics, slider, channel);
        }, (row, screenY, mouseX, mouseY) -> {
            Rect slider = controlRect(row, screenY, controlsW);
            if (!slider.contains(mouseX, mouseY)) {
                return false;
            }
            draggingChannel = channel;
            setChannelFromMouse(slider, channel, mouseX);
            return true;
        });
        return y + ROW_H + ROW_GAP;
    }

    private int actionRow(int x, int y, int w, int controlsW, ConfigFieldId fieldId) {
        if (fieldId == ConfigFieldId.PREVIEW_STATE) {
            addRow(x, y, w, fieldId, (graphics, row, screenY, mouseX, mouseY) -> {
                Rect control = controlRect(row, screenY, controlsW);
                Rect scanning = segment(control, 0, 4);
                Rect running = segment(control, 1, 4);
                Rect done = segment(control, 2, 4);
                Rect failed = segment(control, 3, 4);
                drawButton(graphics, scanning, Component.translatable(ConfigPreviewState.SCANNING.key()), state.previewState != ConfigPreviewState.SCANNING, scanning.contains(mouseX, mouseY));
                drawButton(graphics, running, Component.translatable(ConfigPreviewState.RUNNING.key()), state.previewState != ConfigPreviewState.RUNNING, running.contains(mouseX, mouseY));
                drawButton(graphics, done, Component.translatable(ConfigPreviewState.COMPLETED.key()), state.previewState != ConfigPreviewState.COMPLETED, done.contains(mouseX, mouseY));
                drawButton(graphics, failed, Component.translatable(ConfigPreviewState.FAILED.key()), state.previewState != ConfigPreviewState.FAILED, failed.contains(mouseX, mouseY));
            }, (row, screenY, mouseX, mouseY) -> {
                Rect control = controlRect(row, screenY, controlsW);
                if (segment(control, 0, 4).contains(mouseX, mouseY)) {
                    state.previewState = ConfigPreviewState.SCANNING;
                    return true;
                }
                if (segment(control, 1, 4).contains(mouseX, mouseY)) {
                    state.previewState = ConfigPreviewState.RUNNING;
                    return true;
                }
                if (segment(control, 2, 4).contains(mouseX, mouseY)) {
                    state.previewState = ConfigPreviewState.COMPLETED;
                    return true;
                }
                if (segment(control, 3, 4).contains(mouseX, mouseY)) {
                    state.previewState = ConfigPreviewState.FAILED;
                    return true;
                }
                return false;
            });
        } else if (fieldId == ConfigFieldId.OPEN_PREVIEW) {
            addRow(x, y, w, fieldId, (graphics, row, screenY, mouseX, mouseY) -> {
                Rect control = controlRect(row, screenY, controlsW);
                drawButton(graphics, control, Component.translatable(fieldId.labelKey()), true, control.contains(mouseX, mouseY));
            }, (row, screenY, mouseX, mouseY) -> {
                Rect control = controlRect(row, screenY, controlsW);
                if (!control.contains(mouseX, mouseY)) {
                    return false;
                }
                minecraft.setScreenAndShow(new PopupPreviewScreen(this, state.working.popup, state.previewPayload()));
                return true;
            });
        } else if (fieldId == ConfigFieldId.EXCLUDED_PATHS) {
            int entryCount = Math.max(1, state.working.excludedPaths.size());
            int rowHeight = ROW_H + entryCount * (ROW_H + ROW_GAP);
            addRow(x, y, w, rowHeight, fieldId, (graphics, row, screenY, mouseX, mouseY) -> {
                Rect add = excludedPathsAddRect(row, screenY);
                drawButton(graphics, add, Component.translatable("screen.justenoughbackups.config.increment"), true, add.contains(mouseX, mouseY));

                int listY = screenY + ROW_H + ROW_GAP;
                if (state.working.excludedPaths.isEmpty()) {
                    graphics.text(
                            font,
                            Component.translatable("screen.justenoughbackups.config.excluded_paths.empty"),
                            row.x + ROW_INSET,
                            listY + 11,
                            0xFFAAAAAA,
                            true
                    );
                } else {
                    for (int i = 0; i < state.working.excludedPaths.size(); i++) {
                        Rect field = excludedPathFieldRect(row, screenY, i);
                        Rect remove = excludedPathRemoveRect(row, screenY, i);
                        drawDynamicField(graphics, field, state.focusedExcludedPathIndex != null && state.focusedExcludedPathIndex == i, state.working.excludedPaths.get(i), mouseX, mouseY);
                        drawButton(graphics, remove, Component.translatable("screen.justenoughbackups.config.decrement"), true, remove.contains(mouseX, mouseY));
                    }
                }
            }, (row, screenY, mouseX, mouseY) -> {
                Rect add = excludedPathsAddRect(row, screenY);
                if (add.contains(mouseX, mouseY)) {
                    state.working.excludedPaths.add("");
                    focusExcludedPath(state.working.excludedPaths.size() - 1);
                    validationErrors = validator.validate(state);
                    rebuildRows();
                    return true;
                }

                for (int i = 0; i < state.working.excludedPaths.size(); i++) {
                    Rect remove = excludedPathRemoveRect(row, screenY, i);
                    if (remove.contains(mouseX, mouseY)) {
                        removeExcludedPath(i);
                        validationErrors = validator.validate(state);
                        rebuildRows();
                        return true;
                    }

                    Rect field = excludedPathFieldRect(row, screenY, i);
                    if (field.contains(mouseX, mouseY)) {
                        focusExcludedPath(i);
                        return true;
                    }
                }
                return false;
            });
            return y + rowHeight + ROW_GAP;
        }
        return y + ROW_H + ROW_GAP;
    }

    private int sectionHeaderRow(int x, int y, int w, ConfigFieldId fieldId) {
        addRow(x, y, w, fieldId, (_, _, _, _, _) -> {
        }, (_, _, _, _) -> false);
        return y + ROW_H + ROW_GAP;
    }

    private void addRow(int x, int y, int w, ConfigFieldId fieldId, RowRenderer renderer, RowClick click) {
        rows.add(new ConfigRow(x, y, w, ROW_H, fieldId, fieldId.tooltipKey(), renderer, click));
    }

    private void addRow(int x, int y, int w, int h, ConfigFieldId fieldId, RowRenderer renderer, RowClick click) {
        rows.add(new ConfigRow(x, y, w, h, fieldId, fieldId.tooltipKey(), renderer, click));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int mouseX = graphics.mouseX();
        int mouseY = graphics.mouseY();
        graphics.fill(0, 0, width, height, ScreenChrome.BG_COLOR);
        graphics.centeredText(font, title, width / 2, ScreenChrome.TITLE_Y, ScreenChrome.TITLE_COLOR);
        if (isDedicatedServer()) {
            graphics.centeredText(
                    font,
                    Component.translatable("screen.justenoughbackups.config.dedicated_server_notice"),
                    width / 2,
                    ScreenChrome.TITLE_Y + 11,
                    0xFFFFFF55
            );
        }
        renderTabs(graphics, mouseX, mouseY);
        graphics.horizontalLine(0, width, viewportTop(), ScreenChrome.LINE_COLOR);
        graphics.horizontalLine(0, width, viewportBottom(), ScreenChrome.LINE_COLOR);

        graphics.enableScissor(viewportX(), viewportTop() + 1, viewportRight(), viewportBottom());
        ConfigRow hovered = null;
        for (ConfigRow row : rows) {
            int y = rowScreenY(row) + 1;
            if (y + row.h <= viewportTop() || y >= viewportBottom()) {
                continue;
            }
            int color = isInvalid(row.fieldId) ? ROW_BAD_COLOR : ROW_COLOR;
            graphics.fill(row.x, y, row.x + row.w, y + row.h, color);
            graphics.outline(row.x, y, row.w, row.h, isInvalid(row.fieldId) ? OUTLINE_BAD_COLOR : ScreenChrome.OUTLINE_COLOR);
            graphics.text(font, Component.literal(trimToWidth(Component.translatable(row.fieldId.labelKey()).getString(), Math.max(50, row.w / 2 - 16))), row.x + ROW_INSET, y + 11, 0xFFE0E0E0, true);
            row.renderer.render(graphics, row, y, mouseX, mouseY);
            if (isInsideViewport(mouseY) && mouseX >= row.x && mouseX <= row.x + row.w && mouseY >= y && mouseY <= y + row.h) {
                hovered = row;
            }
        }
        graphics.disableScissor();

        renderScrollbar(graphics);
        renderFooter(graphics, mouseX, mouseY);
        if (hovered != null && !hovered.tooltipKey.isBlank()) {
            drawTooltipBox(graphics, Component.translatable(hovered.tooltipKey).getString(), mouseX, mouseY);
        }
    }

    private static final List<ConfigTab> DEDICATED_TABS = List.of(ConfigTab.HUD, ConfigTab.PREVIEW);
    private static final List<ConfigTab> ALL_TABS = List.of(ConfigTab.values());

    private boolean isDedicatedServer() {
        return minecraft.level != null && !minecraft.hasSingleplayerServer();
    }

    private List<ConfigTab> visibleTabs() {
        return isDedicatedServer() ? DEDICATED_TABS : ALL_TABS;
    }

    private void renderTabs(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        for (ConfigTab tab : visibleTabs()) {
            Rect rect = tabRect(tab);
            drawButton(graphics, rect, Component.translatable(tab.key()), state.selectedTab != tab, rect.contains(mouseX, mouseY));
        }
    }

    private void renderFooter(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int footerY = height - ScreenChrome.OUTER - CONTROL_H;
        if (!validationErrors.isEmpty()) {
            String message = validationErrors.getFirst().message().getString();
            graphics.text(font, Component.literal(trimToWidth(message, Math.max(100, width - 280))), ScreenChrome.OUTER, footerY + 6, 0xFFFF7777, true);
        }
        Rect resetTab = resetTabRect();
        Rect resetAll = resetAllRect();
        Rect save = saveRect();
        drawButton(graphics, resetTab, Component.translatable("screen.justenoughbackups.config.reset_tab"), true, resetTab.contains(mouseX, mouseY));
        drawButton(graphics, resetAll, Component.translatable("screen.justenoughbackups.config.reset_all"), true, resetAll.contains(mouseX, mouseY));
        drawButton(graphics, save, Component.translatable("screen.justenoughbackups.common.save"), validationErrors.isEmpty(), save.contains(mouseX, mouseY));
    }

    private void drawButton(GuiGraphicsExtractor graphics, Rect rect, Component text, boolean active, boolean hovered) {
        ScreenChrome.drawSurfaceButton(graphics, font, new ScreenChrome.Rect(rect.x, rect.y, rect.w, rect.h), text, active, hovered);
    }

    private void drawField(GuiGraphicsExtractor graphics, Rect rect, ConfigFieldId fieldId, String text, int mouseX, int mouseY) {
        boolean focused = fieldId == state.focusedField;
        drawField(graphics, rect, focused, isSecretField(fieldId) ? "•".repeat(text.length()) : text, mouseX, mouseY);
    }

    private boolean isSecretField(ConfigFieldId fieldId) {
        return fieldId == ConfigFieldId.REMOTE_S3_SECRET_KEY || fieldId == ConfigFieldId.REMOTE_WEBDAV_PASSWORD;
    }

    private void drawDynamicField(GuiGraphicsExtractor graphics, Rect rect, boolean focused, String text, int mouseX, int mouseY) {
        drawField(graphics, rect, focused, text.isBlank() && !focused
                ? Component.translatable("screen.justenoughbackups.config.excluded_paths.hint").getString()
                : text, mouseX, mouseY);
    }

    private void drawField(GuiGraphicsExtractor graphics, Rect rect, boolean focused, String text, int mouseX, int mouseY) {
        graphics.fill(rect.x, rect.y, rect.x + rect.w, rect.y + rect.h, focused ? 0xFF202020 : 0xFF151515);
        graphics.outline(rect.x, rect.y, rect.w, rect.h, focused ? 0xFFFFFFFF : rect.contains(mouseX, mouseY) ? 0xFF888888 : 0xFF555555);
        int maxW = Math.max(8, rect.w - 8);
        int start = 0;
        String visible;
        if (focused) {
            int cursor = Math.clamp(state.cursor, 0, text.length());
            while (start < cursor && font.width(text.substring(start, cursor)) > maxW) {
                start++;
            }
            visible = font.plainSubstrByWidth(text.substring(start), maxW);
        } else {
            visible = trimToWidth(text, maxW);
        }
        int color = focused || !text.equals(Component.translatable("screen.justenoughbackups.config.excluded_paths.hint").getString()) ? 0xFFE0E0E0 : 0xFF888888;
        graphics.text(font, visible, rect.x + 4, rect.y + 6, color, true);
        if (focused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            int cursor = Math.clamp(state.cursor, start, text.length());
            int caretX = rect.x + 4 + font.width(text.substring(start, cursor));
            graphics.fill(Math.min(caretX, rect.x + rect.w - 3), rect.y + 4, Math.min(caretX + 1, rect.x + rect.w - 2), rect.y + rect.h - 4, 0xFFFFFFFF);
        }
    }

    private void drawSlider(GuiGraphicsExtractor graphics, Rect rect, ConfigColorChannel channel) {
        int value = channel.extract(state.selectedColor.argb(state.working.popup));
        graphics.fill(rect.x, rect.y + 8, rect.x + rect.w, rect.y + 12, 0xFF303030);
        int knob = rect.x + Math.round((rect.w - 6) * (value / 255.0F));
        graphics.fill(knob, rect.y + 3, knob + 6, rect.y + 17, 0xFFE0E0E0);
        graphics.outline(rect.x, rect.y, rect.w, rect.h, 0xFF555555);
        graphics.centeredText(font, Component.translatable("screen.justenoughbackups.config.channel_value", channel.channelLabel(), value), rect.x + rect.w / 2, rect.y + 6, 0xFFFFFFFF);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return super.mouseClicked(event, doubleClick);
        }
        double mouseX = event.x();
        double mouseY = event.y();
        activeTextInput = null;
        state.focusedField = null;
        state.focusedExcludedPathIndex = null;
        if (handleTabClick(mouseX, mouseY) || handleFooterClick(mouseX, mouseY) || handleScrollbarClick(mouseX, mouseY)) {
            return true;
        }
        if (!isInsideViewport(mouseY)) {
            return true;
        }
        for (ConfigRow row : rows) {
            int y = rowScreenY(row);
            if (mouseX >= row.x && mouseX <= row.x + row.w && mouseY >= y && mouseY <= y + row.h) {
                return row.click.click(row, y, mouseX, mouseY);
            }
        }
        return true;
    }

    private boolean handleTabClick(double mouseX, double mouseY) {
        for (ConfigTab tab : visibleTabs()) {
            if (tabRect(tab).contains(mouseX, mouseY)) {
                state.selectedTab = tab;
                rebuildRows();
                return true;
            }
        }
        return false;
    }

    private Rect tabRect(ConfigTab tab) {
        int availableWidth = width - ScreenChrome.OUTER * 2;
        int areaW = Math.max(1, (availableWidth * 3) / 4);
        int areaX = (width - areaW) / 2;
        int gap = 4;
        List<ConfigTab> tabs = visibleTabs();
        int tabCount = tabs.size();
        int tabW = Math.max(1, (areaW - gap * (tabCount - 1)) / tabCount);
        int index = Math.max(0, tabs.indexOf(tab));
        int tabX = areaX + index * (tabW + gap);
        int actualWidth = Math.max(1, index == tabCount - 1 ? areaX + areaW - tabX : tabW);
        return new Rect(tabX, TAB_Y, actualWidth, TAB_H);
    }

    private boolean handleFooterClick(double mouseX, double mouseY) {
        if (resetTabRect().contains(mouseX, mouseY)) {
            state.resetTab(state.selectedTab);
            clearInputsForTab(state.selectedTab);
            rebuildRows();
            return true;
        }
        if (resetAllRect().contains(mouseX, mouseY)) {
            state.resetAll();
            rebuildRows();
            return true;
        }
        if (saveRect().contains(mouseX, mouseY) && validationErrors.isEmpty()) {
            saveAndClose();
            return true;
        }
        return mouseY >= footerTop();
    }

    private boolean handleScrollbarClick(double mouseX, double mouseY) {
        if (!hasScrollbar() || mouseX < scrollbarX() - 4 || mouseX > scrollbarX() + SCROLL_W + 4 || mouseY < viewportTop() || mouseY > viewportBottom()) {
            return false;
        }
        int thumbY = scrollbarThumbY();
        int thumbH = scrollbarThumbHeight();
        draggingScrollbar = true;
        scrollbarDragOffset = mouseY >= thumbY && mouseY <= thumbY + thumbH ? (int) mouseY - thumbY : thumbH / 2;
        setScrollForThumb((int) mouseY);
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (draggingScrollbar) {
            setScrollForThumb((int) event.y());
            return true;
        }
        if (draggingChannel != null) {
            ConfigRow row = rowForChannel(draggingChannel);
            if (row != null) {
                setChannelFromMouse(controlRect(row, rowScreenY(row), controlsWidthForRow(row)), draggingChannel, event.x());
            }
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        draggingScrollbar = false;
        draggingChannel = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int next = Math.clamp(state.currentScroll() - (int) Math.signum(scrollY) * (ROW_H + ROW_GAP), 0, maxScroll());
        state.setCurrentScroll(next);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            activeTextInput = null;
            onClose();
            return true;
        }
        if (activeTextInput != null) {
            if (event.key() == InputConstants.KEY_RETURN) {
                activeTextInput = null;
                state.focusedField = null;
                return true;
            }
            activeTextInput.keyPressed(event);
            state.cursor = activeTextInput.getCursorPosition();
            return true;
        }
        if (state.focusedExcludedPathIndex != null) {
            String text = excludedPathValue(state.focusedExcludedPathIndex);
            switch (event.key()) {
                case InputConstants.KEY_BACKSPACE -> {
                    if (state.cursor > 0 && !text.isEmpty()) {
                        updateExcludedPath(state.focusedExcludedPathIndex, text.substring(0, state.cursor - 1) + text.substring(state.cursor));
                        state.cursor--;
                    }
                    return true;
                }
                case InputConstants.KEY_DELETE -> {
                    if (state.cursor < text.length()) {
                        updateExcludedPath(state.focusedExcludedPathIndex, text.substring(0, state.cursor) + text.substring(state.cursor + 1));
                    }
                    return true;
                }
                case InputConstants.KEY_LEFT -> {
                    state.cursor = Math.max(0, state.cursor - 1);
                    return true;
                }
                case InputConstants.KEY_RIGHT -> {
                    state.cursor = Math.min(text.length(), state.cursor + 1);
                    return true;
                }
                case InputConstants.KEY_HOME -> {
                    state.cursor = 0;
                    return true;
                }
                case InputConstants.KEY_END -> {
                    state.cursor = text.length();
                    return true;
                }
                case InputConstants.KEY_RETURN -> {
                    state.focusedExcludedPathIndex = null;
                    return true;
                }
                default -> {
                    return true;
                }
            }
        }
        if (state.focusedField == null) {
            return super.keyPressed(event);
        }
        String text = state.rawInputs.getOrDefault(state.focusedField, "");
        switch (event.key()) {
            case InputConstants.KEY_BACKSPACE -> {
                if (state.cursor > 0 && !text.isEmpty()) {
                    state.rawInputs.put(state.focusedField, text.substring(0, state.cursor - 1) + text.substring(state.cursor));
                    state.cursor--;
                    applyFocusedField();
                }
                return true;
            }
            case InputConstants.KEY_DELETE -> {
                if (state.cursor < text.length()) {
                    state.rawInputs.put(state.focusedField, text.substring(0, state.cursor) + text.substring(state.cursor + 1));
                    applyFocusedField();
                }
                return true;
            }
            case InputConstants.KEY_LEFT -> {
                state.cursor = Math.max(0, state.cursor - 1);
                return true;
            }
            case InputConstants.KEY_RIGHT -> {
                state.cursor = Math.min(text.length(), state.cursor + 1);
                return true;
            }
            case InputConstants.KEY_HOME -> {
                state.cursor = 0;
                return true;
            }
            case InputConstants.KEY_END -> {
                state.cursor = text.length();
                return true;
            }
            case InputConstants.KEY_RETURN -> {
                state.focusedField = null;
                return true;
            }
            default -> {
                return true;
            }
        }
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (activeTextInput != null) {
            return activeTextInput.charTyped(event);
        }
        if (!event.isAllowedChatCharacter()) {
            return false;
        }
        if (state.focusedExcludedPathIndex != null) {
            String text = excludedPathValue(state.focusedExcludedPathIndex);
            String inserted = event.codepointAsString();
            if (text.length() + inserted.length() > maxLengthFor(ConfigFieldId.EXCLUDED_PATHS)) {
                return true;
            }
            updateExcludedPath(state.focusedExcludedPathIndex, text.substring(0, state.cursor) + inserted + text.substring(state.cursor));
            state.cursor += inserted.length();
            return true;
        }
        if (state.focusedField == null) {
            return false;
        }
        String text = state.rawInputs.getOrDefault(state.focusedField, "");
        String inserted = event.codepointAsString();
        int maxLength = maxLengthFor(state.focusedField);
        if (text.length() + inserted.length() > maxLength) {
            return true;
        }
        state.rawInputs.put(state.focusedField, text.substring(0, state.cursor) + inserted + text.substring(state.cursor));
        state.cursor += inserted.length();
        applyFocusedField();
        return true;
    }

    private void applyFocusedField() {
        if (state.focusedField == null) {
            return;
        }
        String input = state.rawInputs.getOrDefault(state.focusedField, "");
        switch (state.focusedField) {
            case INTERVAL_MINUTES -> parseInt(input).ifPresent(value -> state.working.automaticIntervalMinutes = value);
            case AUTOMATIC_BACKUP_WARNING_MINUTES -> parseInt(input).ifPresent(value -> state.working.automaticBackupWarningMinutes = value);
            case AUTOMATIC_FULL_INTERVAL_MINUTES -> parseInt(input).ifPresent(value -> state.working.automaticSchedule.full.intervalMinutes = value);
            case AUTOMATIC_PARTIAL_INTERVAL_MINUTES -> parseInt(input).ifPresent(value -> state.working.automaticSchedule.partial.intervalMinutes = value);
            case AUTOMATIC_DIFFERENTIAL_INTERVAL_MINUTES -> parseInt(input).ifPresent(value -> state.working.automaticSchedule.differential.intervalMinutes = value);
            case STARTUP_FULL_MINIMUM_AGE -> parseInt(input).ifPresent(value -> state.working.startupBackupThreshold.fullMinutes = value);
            case STARTUP_PARTIAL_MINIMUM_AGE -> parseInt(input).ifPresent(value -> state.working.startupBackupThreshold.partialMinutes = value);
            case STARTUP_DIFFERENTIAL_MINIMUM_AGE -> parseInt(input).ifPresent(value -> state.working.startupBackupThreshold.differentialMinutes = value);
            case KEEP_FULL -> parseInt(input).ifPresent(value -> state.working.retention.full = value);
            case KEEP_PARTIAL -> parseInt(input).ifPresent(value -> state.working.retention.incremental = value);
            case KEEP_DIFFERENTIAL -> parseInt(input).ifPresent(value -> state.working.retention.differential = value);
            case MAX_TOTAL_SIZE_MB -> parseInt(input).ifPresent(value -> state.working.retention.maxTotalSizeMb = value);
            case MINIMUM_FREE_SPACE_RESERVE_MB -> parseInt(input).ifPresent(value -> state.working.minimumFreeSpaceReserveMb = value);
            case WATCHDOG_TIMEOUT_SECONDS -> parseInt(input).ifPresent(value -> state.working.watchdogTimeoutSeconds = value);
            case THREAD_COUNT -> parseInt(input).ifPresent(value -> state.working.threadCount = value);
            case DEFLATE_COMPRESSION_LEVEL -> parseInt(input).ifPresent(value -> state.working.deflateCompressionLevel = value);
            case ZSTD_COMPRESSION_LEVEL -> parseInt(input).ifPresent(value -> state.working.zstdCompressionLevel = value);
            case REMOTE_STORAGE_RETRIES -> parseInt(input).ifPresent(value -> state.working.remoteStorage.maxRetries = value);
            case PERMISSION_LEVEL -> parseInt(input).ifPresent(value -> state.working.commandPermissionLevel = value);
            case BACKUP_DIRECTORY -> state.working.backupDirectory = input;
            case TEMP_DIRECTORY -> state.working.tempBackupDirectory = input;
            case AUTOMATIC_FULL_CRON -> state.working.automaticSchedule.full.cron = input;
            case AUTOMATIC_FULL_TIMEZONE -> state.working.automaticSchedule.full.timezone = input;
            case AUTOMATIC_DIFFERENTIAL_CRON -> state.working.automaticSchedule.differential.cron = input;
            case AUTOMATIC_DIFFERENTIAL_TIMEZONE -> state.working.automaticSchedule.differential.timezone = input;
            case AUTOMATIC_PARTIAL_CRON -> state.working.automaticSchedule.partial.cron = input;
            case AUTOMATIC_PARTIAL_TIMEZONE -> state.working.automaticSchedule.partial.timezone = input;
            case REMOTE_S3_ENDPOINT -> state.working.remoteStorage.s3Endpoint = input;
            case REMOTE_S3_REGION -> state.working.remoteStorage.s3Region = input;
            case REMOTE_S3_BUCKET -> state.working.remoteStorage.s3Bucket = input;
            case REMOTE_S3_PREFIX -> state.working.remoteStorage.s3Prefix = input;
            case REMOTE_S3_ACCESS_KEY -> state.working.remoteStorage.s3AccessKey = input;
            case REMOTE_S3_SECRET_KEY -> state.working.remoteStorage.s3SecretKey = input;
            case REMOTE_WEBDAV_URL -> state.working.remoteStorage.webDavUrl = input;
            case REMOTE_WEBDAV_PREFIX -> state.working.remoteStorage.webDavPrefix = input;
            case REMOTE_WEBDAV_USERNAME -> state.working.remoteStorage.webDavUsername = input;
            case REMOTE_WEBDAV_PASSWORD -> state.working.remoteStorage.webDavPassword = input;
            case POPUP_TITLE -> state.working.popup.title = input;
            case POPUP_RUNNING_TEXT -> state.working.popup.runningText = input;
            case POPUP_SCANNING_TEXT -> state.working.popup.scanningText = input;
            case POPUP_COMPLETED_TEXT -> state.working.popup.completedText = input;
            case POPUP_FAILED_TEXT -> state.working.popup.failedText = input;
            case POPUP_BACKGROUND_COLOR, POPUP_RUNNING_COLOR, POPUP_COMPLETED_COLOR, POPUP_FAILED_COLOR, POPUP_TEXT_COLOR -> {
                ConfigColor.parse(input).ifPresent(color -> colorTarget(state.focusedField).set(state.working.popup, ConfigColor.format(color)));
            }
            default -> {
            }
        }
        validationErrors = validateVisibleTabs();
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    public void refreshAfterPreview() {
        rebuildWidgets();
    }

    private void saveAndClose() {
        validationErrors = validateVisibleTabs();
        if (validationErrors.isEmpty()) {
            BackupConfig.saveAndApply(state.working);
            minecraft.setScreenAndShow(parent);
        }
    }

    private List<ValidationError> validateVisibleTabs() {
        List<ConfigTab> tabs = visibleTabs();
        return validator.validate(state).stream()
                .filter(error -> tabs.contains(error.fieldId().tab()))
                .toList();
    }

    private void clearInputsForTab(ConfigTab tab) {
        state.rawInputs.keySet().removeIf(fieldId -> fieldId.tab() == tab);
        state.focusedField = null;
        state.focusedExcludedPathIndex = null;
    }

    private boolean isInvalid(ConfigFieldId fieldId) {
        for (ValidationError error : validationErrors) {
            if (error.fieldId() == fieldId) {
                return true;
            }
        }
        return false;
    }

    private void clampPreviewPosition() {
        PopupPositioning.clampAndRemember(font, state.working.popup, state.previewPayload(), width, height);
    }

    private int contentX() {
        return ScreenChrome.contentX();
    }

    private int contentWidth() {
        return Math.max(1, ScreenChrome.contentWidth(width) - SCROLL_GUTTER);
    }

    private int controlWidth(int rowW) {
        return Math.clamp(rowW / 2, Math.min(72, rowW - ROW_INSET * 2), Math.max(72, rowW - ROW_INSET * 2));
    }

    private Rect controlRect(ConfigRow row, int screenY, int requestedW) {
        int available = Math.max(1, row.w - ROW_INSET * 2);
        int controlW = Math.clamp(requestedW, Math.min(available, 56), available);
        return new Rect(row.x + row.w - ROW_INSET - controlW, screenY + 6, controlW, CONTROL_H);
    }

    private Rect segment(Rect rect, int index, int count) {
        int gap = 4;
        int each = (rect.w - gap * (count - 1)) / count;
        int x = rect.x + index * (each + gap);
        int width = index == count - 1 ? rect.x + rect.w - x : each;
        return new Rect(x, rect.y, width, rect.h);
    }

    private int rowScreenY(ConfigRow row) {
        return viewportTop() + row.y - state.currentScroll();
    }

    private int maxScroll() {
        int contentH = 0;
        for (ConfigRow row : rows) {
            contentH = Math.max(contentH, row.y + row.h);
        }
        return Math.max(0, contentH - viewportHeight());
    }

    private void clampScroll() {
        state.setCurrentScroll(Math.clamp(state.currentScroll(), 0, maxScroll()));
    }

    private int viewportX() {
        return ScreenChrome.contentX();
    }

    private int viewportRight() {
        return ScreenChrome.viewportRight(width);
    }

    private int viewportTop() {
        return ScreenChrome.viewportTop();
    }

    private int viewportBottom() {
        return footerTop();
    }

    private int viewportHeight() {
        return Math.max(1, viewportBottom() - viewportTop());
    }

    private int footerTop() {
        return ScreenChrome.footerTop(height);
    }

    private boolean isInsideViewport(double mouseY) {
        return mouseY >= viewportTop() && mouseY <= viewportBottom();
    }

    private boolean hasScrollbar() {
        return maxScroll() > 0;
    }

    private int scrollbarX() {
        return ScreenChrome.viewportRight(width) - (SCROLL_GUTTER + SCROLL_W) / 2;
    }

    private int scrollbarThumbHeight() {
        if (!hasScrollbar()) {
            return viewportHeight();
        }
        return Math.clamp((viewportHeight() * viewportHeight()) / (viewportHeight() + maxScroll()), MIN_THUMB_H, viewportHeight());
    }

    private int scrollbarThumbY() {
        int max = maxScroll();
        int travel = Math.max(1, viewportHeight() - scrollbarThumbHeight());
        return max == 0 ? viewportTop() : viewportTop() + state.currentScroll() * travel / max;
    }

    private void renderScrollbar(GuiGraphicsExtractor graphics) {
        if (!hasScrollbar()) {
            return;
        }
        int x = scrollbarX();
        graphics.fill(x, viewportTop() + 3, x + SCROLL_W, viewportBottom() - 3, 0x66181818);
        int thumbY = scrollbarThumbY();
        graphics.fill(x, thumbY, x + SCROLL_W, thumbY + scrollbarThumbHeight(), draggingScrollbar ? 0xFFFFFFFF : 0xFF8A8A8A);
    }

    private void setScrollForThumb(int mouseY) {
        int thumbH = scrollbarThumbHeight();
        int travel = Math.max(1, viewportHeight() - thumbH);
        int y = Math.clamp(mouseY - scrollbarDragOffset, viewportTop(), viewportBottom() - thumbH);
        state.setCurrentScroll(Math.clamp((y - viewportTop()) * maxScroll() / travel, 0, maxScroll()));
    }

    private void setChannelFromMouse(Rect rect, ConfigColorChannel channel, double mouseX) {
        int value = Math.clamp((int) Math.round(((mouseX - rect.x) / Math.max(1.0D, rect.w - 1)) * 255.0D), 0, 255);
        int color = state.selectedColor.argb(state.working.popup);
        state.selectedColor.set(state.working.popup, ConfigColor.format(channel.apply(color, value)));
        state.rawInputs.put(colorFieldId(state.selectedColor), state.selectedColor.get(state.working.popup));
        validationErrors = validateVisibleTabs();
    }

    private ConfigFieldId colorFieldId(ConfigColorTarget target) {
        return switch (target) {
            case BACKGROUND -> ConfigFieldId.POPUP_BACKGROUND_COLOR;
            case RUNNING -> ConfigFieldId.POPUP_RUNNING_COLOR;
            case COMPLETED -> ConfigFieldId.POPUP_COMPLETED_COLOR;
            case FAILED -> ConfigFieldId.POPUP_FAILED_COLOR;
            case TEXT -> ConfigFieldId.POPUP_TEXT_COLOR;
        };
    }

    private ConfigRow rowForChannel(ConfigColorChannel channel) {
        ConfigFieldId fieldId = switch (channel) {
            case ALPHA -> ConfigFieldId.POPUP_CHANNEL_A;
            case RED -> ConfigFieldId.POPUP_CHANNEL_R;
            case GREEN -> ConfigFieldId.POPUP_CHANNEL_G;
            case BLUE -> ConfigFieldId.POPUP_CHANNEL_B;
        };
        for (ConfigRow row : rows) {
            if (row.fieldId == fieldId) {
                return row;
            }
        }
        return null;
    }

    private Rect resetTabRect() {
        int y = height - ScreenChrome.OUTER - CONTROL_H;
        int x = Math.max(ScreenChrome.OUTER, width - ScreenChrome.OUTER - 248);
        return new Rect(x, y, 72, CONTROL_H);
    }

    private Rect resetAllRect() {
        Rect resetTab = resetTabRect();
        return new Rect(resetTab.x + 78, resetTab.y, 76, CONTROL_H);
    }

    private Rect saveRect() {
        Rect resetTab = resetTabRect();
        return new Rect(resetTab.x + 190, resetTab.y, 58, CONTROL_H);
    }

    private void focusField(ConfigFieldId id, String value) {
        state.focusedField = id;
        state.focusedExcludedPathIndex = null;
        state.rawInputs.putIfAbsent(id, value);
        state.cursor = state.rawInputs.get(id).length();

        EditBox input = new EditBox(font, 0, 0, 1, 1, Component.empty());
        input.setMaxLength(maxLengthFor(id));
        input.setCanLoseFocus(false);
        input.setFocused(true);
        activeTextInput = input;
        input.setResponder(text -> {
            if (state.focusedField != id) return;
            state.rawInputs.put(id, text);
            state.cursor = input.getCursorPosition();
            applyFocusedField();
        });
        input.setValue(state.rawInputs.get(id));
        state.cursor = input.getCursorPosition();
    }

    private void focusExcludedPath(int index) {
        activeTextInput = null;
        state.focusedField = null;
        state.focusedExcludedPathIndex = index;
        state.cursor = excludedPathValue(index).length();
    }

    private String excludedPathValue(int index) {
        if (index < 0 || index >= state.working.excludedPaths.size()) {
            return "";
        }
        return value(state.working.excludedPaths.get(index));
    }

    private void updateExcludedPath(int index, String value) {
        if (index < 0 || index >= state.working.excludedPaths.size()) {
            return;
        }
        state.working.excludedPaths.set(index, value);
        validationErrors = validator.validate(state);
    }

    private void removeExcludedPath(int index) {
        if (index < 0 || index >= state.working.excludedPaths.size()) {
            return;
        }
        state.working.excludedPaths.remove(index);
        if (state.focusedExcludedPathIndex == null) {
            return;
        }
        if (state.focusedExcludedPathIndex == index) {
            state.focusedExcludedPathIndex = null;
            state.cursor = 0;
        } else if (state.focusedExcludedPathIndex > index) {
            state.focusedExcludedPathIndex--;
        }
    }

    private Rect excludedPathsAddRect(ConfigRow row, int screenY) {
        Rect control = controlRect(row, screenY, Math.min(controlsWidthForRow(row), 48));
        return new Rect(control.x + control.w - LIST_BUTTON_W, control.y, LIST_BUTTON_W, CONTROL_H);
    }

    private Rect excludedPathFieldRect(ConfigRow row, int screenY, int index) {
        int y = screenY + ROW_H + ROW_GAP + index * (ROW_H + ROW_GAP) + 6;
        int x = row.x + ROW_INSET;
        int w = row.w - ROW_INSET * 2 - LIST_BUTTON_W - 6;
        return new Rect(x, y, w, CONTROL_H);
    }

    private Rect excludedPathRemoveRect(ConfigRow row, int screenY, int index) {
        Rect field = excludedPathFieldRect(row, screenY, index);
        return new Rect(field.x + field.w + 6, field.y, LIST_BUTTON_W, CONTROL_H);
    }

    private int controlsWidthForRow(ConfigRow row) {
        return Math.min(row.w, Math.clamp(row.w / 2, 80, 240));
    }

    private Component toggleMessage(boolean enabled) {
        return Component.translatable(enabled ? "screen.justenoughbackups.config.toggle.on" : "screen.justenoughbackups.config.toggle.off");
    }

    private String cachedTooltipText;
    private int cachedTooltipMaxWidth = -1;
    private List<String> cachedTooltipLines = List.of();
    private int cachedTooltipWidth;

    private void drawTooltipBox(GuiGraphicsExtractor graphics, String tooltip, int mouseX, int mouseY) {
        int maxTextWidth = Math.max(80, Math.min(320, width - 24));
        if (!tooltip.equals(cachedTooltipText) || maxTextWidth != cachedTooltipMaxWidth) {
            cachedTooltipText = tooltip;
            cachedTooltipMaxWidth = maxTextWidth;
            cachedTooltipLines = wrapTooltip(tooltip, maxTextWidth);
            int maxW = 0;
            for (String line : cachedTooltipLines) {
                maxW = Math.max(maxW, font.width(line));
            }
            cachedTooltipWidth = maxW + 12;
        }
        List<String> lines = cachedTooltipLines;
        int tooltipW = cachedTooltipWidth;
        int tooltipH = lines.size() * 11 + 8;
        int x = Math.clamp(mouseX + 12, 6, Math.max(6, width - tooltipW - 6));
        int y = Math.clamp(mouseY + 12, 6, Math.max(6, height - tooltipH - 6));
        graphics.fill(x, y, x + tooltipW, y + tooltipH, 0xF0101010);
        graphics.outline(x, y, tooltipW, tooltipH, 0xFF707070);
        for (int i = 0; i < lines.size(); i++) {
            graphics.text(font, lines.get(i), x + 6, y + 5 + i * 11, 0xFFE0E0E0, true);
        }
    }

    private List<String> wrapTooltip(String tooltip, int maxWidth) {
        List<String> wrapped = new ArrayList<>();
        for (String paragraph : tooltip.replace("\\n", "\n").split("\\R", -1)) {
            if (paragraph.isBlank()) {
                wrapped.add("");
                continue;
            }
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.split("\\s+")) {
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (!line.isEmpty() && font.width(candidate) > maxWidth) {
                    wrapped.add(line.toString());
                    line.setLength(0);
                    line.append(word);
                } else {
                    if (!line.isEmpty()) line.append(' ');
                    line.append(word);
                }
            }
            wrapped.add(line.toString());
        }
        return wrapped;
    }

    private String trimToWidth(String text, int maxWidth) {
        String value = value(text);
        if (font.width(value) <= maxWidth) {
            return value;
        }
        String suffix = "...";
        int allowed = Math.max(0, maxWidth - font.width(suffix));
        return font.plainSubstrByWidth(value, allowed) + suffix;
    }

    private int maxLengthFor(ConfigFieldId fieldId) {
        return ConfigFieldSpecs.forTab(fieldId.tab()).stream()
                .filter(spec -> spec.id() == fieldId)
                .findFirst()
                .map(ConfigFieldSpec::maxLength)
                .orElse(256);
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private static Optional<Integer> parseInt(String value) {
        try {
            return Optional.of(Integer.parseInt(value.trim()));
        } catch (NumberFormatException exception) {
            return Optional.empty();
        }
    }

    @FunctionalInterface
    private interface RowRenderer {
        void render(GuiGraphicsExtractor graphics, ConfigRow row, int screenY, int mouseX, int mouseY);
    }

    @FunctionalInterface
    private interface RowClick {
        boolean click(ConfigRow row, int screenY, double mouseX, double mouseY);
    }

    private record ConfigRow(int x, int y, int w, int h, ConfigFieldId fieldId, String tooltipKey, RowRenderer renderer, RowClick click) {
    }

    private record Rect(int x, int y, int w, int h) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        }
    }
}
