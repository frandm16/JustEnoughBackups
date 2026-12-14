package com.frandm.justenoughbackups.backup;

import com.frandm.justenoughbackups.config.BackupConfig;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;

public final class BackupPermissions {
    private BackupPermissions() {
    }

    public static boolean hasConfiguredPermission(CommandSourceStack source) {
        PermissionLevel level = PermissionLevel.byId(BackupConfig.get().commandPermissionLevel);
        return source.permissions().hasPermission(new Permission.HasCommandLevel(level));
    }

    public static boolean hasConfiguredPermission(PermissionContext context) {
        PermissionLevel level = PermissionLevel.byId(BackupConfig.get().commandPermissionLevel);
        return context.permissionLevel().isEqualOrHigherThan(level);
    }

    public static boolean hasConfiguredPermission(ServerPlayer player) {
        return hasConfiguredPermission(player.createCommandSourceStack());
    }
}
