package com.tetogotchi.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.progression.ProgressionHooks;
import com.tetogotchi.progression.SkillBranch;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.Optional;

/** Operator test helpers. All changes go through server-side companion methods and are owner-bound. */
public final class TetogotchiCommand {
    private static final SuggestionProvider<ServerCommandSource> BRANCH_SUGGESTIONS = (context, builder) -> {
        for (SkillBranch branch : SkillBranch.values()) {
            builder.suggest(branch.id());
        }
        return builder.buildFuture();
    };

    private TetogotchiCommand() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("tetogotchi")
                        .requires(CommandManager.requirePermissionLevel(CommandManager.GAMEMASTERS_CHECK))
                        .then(CommandManager.literal("sonic")
                                .then(CommandManager.argument("tier", IntegerArgumentType.integer(0, 2))
                                        .executes(context -> setSonicTier(context, IntegerArgumentType.getInteger(context, "tier")))))
                        .then(CommandManager.literal("xp")
                                .then(CommandManager.argument("branch", StringArgumentType.word())
                                        .suggests(BRANCH_SUGGESTIONS)
                                        .then(CommandManager.argument("amount", IntegerArgumentType.integer(1, 10000))
                                                .executes(context -> addXp(context, StringArgumentType.getString(context, "branch"),
                                                        IntegerArgumentType.getInteger(context, "amount"))))))
                        .then(CommandManager.literal("refresh")
                                .executes(context -> refresh(context)))
                ));
    }

    private static Optional<TetoEntity> requireCompanion(CommandContext<ServerCommandSource> context, ServerPlayerEntity player) {
        Optional<TetoEntity> companion = ProgressionHooks.findNearbyOwned(player, 32.0D);
        if (companion.isEmpty()) {
            context.getSource().sendError(Text.translatable("command.tetogotchi.not_found"));
        }
        return companion;
    }

    private static int setSonicTier(CommandContext<ServerCommandSource> context, int tier) {
        ServerPlayerEntity player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendError(Text.translatable("command.tetogotchi.player_only"));
            return 0;
        }
        Optional<TetoEntity> companion = requireCompanion(context, player);
        if (companion.isEmpty()) {
            return 0;
        }
        TetoEntity teto = companion.get();
        teto.adminSetSonicTier(tier);
        teto.syncToOwner(player);
        context.getSource().sendFeedback(() -> Text.translatable("command.tetogotchi.sonic_set", tier).formatted(Formatting.AQUA), false);
        return tier;
    }

    private static int addXp(CommandContext<ServerCommandSource> context, String branchId, int amount) {
        SkillBranch branch = SkillBranch.byId(branchId);
        if (branch == null) {
            context.getSource().sendError(Text.translatable("command.tetogotchi.unknown_branch", branchId));
            return 0;
        }
        ServerPlayerEntity player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendError(Text.translatable("command.tetogotchi.player_only"));
            return 0;
        }
        Optional<TetoEntity> companion = requireCompanion(context, player);
        if (companion.isEmpty()) {
            return 0;
        }
        TetoEntity teto = companion.get();
        teto.adminAddSkillXp(branch, amount);
        teto.syncToOwner(player);
        context.getSource().sendFeedback(() -> Text.translatable("command.tetogotchi.xp_added", amount, branch.displayName()).formatted(Formatting.GREEN), false);
        return amount;
    }

    private static int refresh(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendError(Text.translatable("command.tetogotchi.player_only"));
            return 0;
        }
        Optional<TetoEntity> companion = requireCompanion(context, player);
        if (companion.isEmpty()) {
            return 0;
        }
        TetoEntity teto = companion.get();
        int completed = teto.refreshProgressTree().size();
        teto.syncToOwner(player);
        context.getSource().sendFeedback(() -> Text.translatable("command.tetogotchi.refreshed", completed).formatted(Formatting.GREEN), false);
        return completed;
    }
}
